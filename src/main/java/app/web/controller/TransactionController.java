package app.web.controller;

import app.analytics.model.Dealings;
import app.analytics.service.AnalyticsService;
import app.analytics.service.CategoryService;
import app.card.model.Shop;
import app.card.service.BlockedShopService;
import app.card.service.RecurringPaymentService;
import app.group.model.BillGroup;
import app.group.service.GroupBillService;
import app.group.service.GroupService;
import app.language.Texts;
import app.security.UserData;
import app.transaction.model.Transaction;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionPeriod;
import app.transaction.model.TransactionStatus;
import app.transaction.service.TransactionService;
import app.user.model.User;
import app.user.service.UserService;
import app.wallet.model.Wallet;
import app.web.DialogForms;
import app.web.dto.CategoryRequest;
import app.web.dto.TransactionFilter;
import app.web.mapper.DtoMapper;
import app.web.view.FilterMenu;
import app.web.view.Movement;
import app.web.view.Statement;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/transactions")
public class TransactionController {

    private static final int PAGE_SIZE = 25;

    /** Excel takes a file for UTF-8 only if it begins with this. */
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    private final TransactionService transactionService;
    private final AnalyticsService analyticsService;
    private final CategoryService categoryService;
    private final RecurringPaymentService recurringService;
    private final BlockedShopService blockedShopService;
    private final GroupService groupService;
    private final UserService userService;
    private final DialogForms dialogForms;

    @Autowired
    public TransactionController(TransactionService transactionService, AnalyticsService analyticsService,
                                 CategoryService categoryService, RecurringPaymentService recurringService,
                                 BlockedShopService blockedShopService, GroupService groupService,
                                 UserService userService, DialogForms dialogForms) {
        this.transactionService = transactionService;
        this.analyticsService = analyticsService;
        this.categoryService = categoryService;
        this.recurringService = recurringService;
        this.blockedShopService = blockedShopService;
        this.groupService = groupService;
        this.userService = userService;
        this.dialogForms = dialogForms;
    }

    /** @param unreadable catches parts of the address that make no sense, which then do not limit anything */
    @GetMapping
    public ModelAndView getTransactionHistory(@ModelAttribute("filter") TransactionFilter filter,
                                              BindingResult unreadable,
                                              @RequestParam(defaultValue = "1") String page,
                                              @AuthenticationPrincipal UserData userData) {
        Page<Transaction> found = getPage(userData.getUserId(), filter, page);

        Map<LocalDate, List<Movement>> days = found.stream()
                .map(transaction -> DtoMapper.toMovement(transaction, userData.getUsername()))
                .collect(Collectors.groupingBy(
                        movement -> movement.getCreatedOn().toLocalDate(), LinkedHashMap::new, Collectors.toList()));

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("transactions");
        modelAndView.addObject("days", days);
        modelAndView.addObject("total", found.getTotalElements());
        modelAndView.addObject("page", found.getNumber() + 1);
        modelAndView.addObject("pages", found.getTotalPages());
        modelAndView.addObject("menus", getMenus(filter, getWalletNames(userData)));

        return modelAndView;
    }

    private Page<Transaction> getPage(UUID userId, TransactionFilter filter, String page) {
        int wanted = page.matches("[1-9]\\d{0,6}") ? Integer.parseInt(page) - 1 : 0;
        Page<Transaction> found = transactionService.search(userId, filter, wanted, PAGE_SIZE);

        return found.isEmpty() && found.getTotalPages() > 0
                ? transactionService.search(userId, filter, found.getTotalPages() - 1, PAGE_SIZE)
                : found;
    }

    private static List<FilterMenu> getMenus(TransactionFilter filter, Map<UUID, String> walletNames) {
        Map<Object, String> periods = new LinkedHashMap<>();
        for (TransactionPeriod period : TransactionPeriod.values()) {
            periods.put(period, Texts.of(period.getLabel()));
        }
        Map<Object, String> statuses = new LinkedHashMap<>();
        for (TransactionStatus status : TransactionStatus.values()) {
            statuses.put(status, Texts.of(status.getLabel()));
        }
        Map<Object, String> categories = new LinkedHashMap<>();
        for (TransactionCategory category : TransactionCategory.values()) {
            categories.put(category, Texts.of(category.getLabel()));
        }

        List<FilterMenu> menus = new ArrayList<>();
        if (walletNames.size() > 1) {
            menus.add(new FilterMenu("wallet", Texts.of("All wallets"), filter.getWallet(),
                    new LinkedHashMap<>(walletNames)));
        }
        menus.add(new FilterMenu("period", Texts.of("Any time"), filter.getPeriod(), periods));
        menus.add(new FilterMenu("category", Texts.of("Any category"), filter.getCategory(), categories));
        menus.add(new FilterMenu("status", Texts.of("Any status"), filter.getStatus(), statuses));
        return menus;
    }

    /** In the order the wallets page has them. */
    private Map<UUID, String> getWalletNames(UserData userData) {
        Map<UUID, String> names = new LinkedHashMap<>();
        for (Wallet wallet : userService.getById(userData.getUserId()).getWallets()) {
            names.put(wallet.getId(), wallet.getNickname());
        }
        return names;
    }

    /** Everything that matches the filter, not only the page that is open. */
    @GetMapping("/statement")
    public ResponseEntity<byte[]> getStatement(@ModelAttribute("filter") TransactionFilter filter,
                                               BindingResult unreadable,
                                               @AuthenticationPrincipal UserData userData) {
        List<Movement> movements = transactionService.searchAll(userData.getUserId(), filter).stream()
                .map(transaction -> DtoMapper.toMovement(transaction, userData.getUsername()))
                .toList();
        Map<String, String> walletNames = getWalletNames(userData).entrySet().stream()
                .collect(Collectors.toMap(wallet -> wallet.getKey().toString(), Map.Entry::getValue));

        String file = BYTE_ORDER_MARK + Statement.of(movements, walletNames);

        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("smart-wallet-" + LocalDate.now() + ".csv").build().toString())
                .body(file.getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/{id}")
    public ModelAndView getTransaction(@PathVariable UUID id, @AuthenticationPrincipal UserData userData) {
        Transaction transaction = transactionService.getOwnById(id, userData.getUserId());
        Movement movement = DtoMapper.toMovement(transaction, userData.getUsername());

        ModelAndView modelAndView = new ModelAndView();
        modelAndView.setViewName("transaction-result");
        modelAndView.addObject("movement", movement);
        modelAndView.addObject("categories",
                CategoryService.canChange(transaction) ? TransactionCategory.spending() : List.of());
        modelAndView.addObject("wallet", getWalletNames(userData).entrySet().stream()
                .filter(wallet -> wallet.getKey().toString().equals(movement.getWalletId()))
                .map(Map.Entry::getValue).findFirst().orElse(null));

        analyticsService.dealingsAround(transaction, userData.getUsername()).ifPresent(dealings -> modelAndView
                .addObject("dealings", dealings)
                .addObject("categoryForAll", categoryService.getForAll(userData.getUserId(), dealings).orElse(null))
                .addObject("others", dealings.others().stream()
                        .map(other -> DtoMapper.toMovement(other, userData.getUsername())).toList()));

        // With a card of somebody else, blocking the shop would change nothing
        Shop.of(transaction).filter(shop -> transaction.getMadeBy() == null).ifPresent(shop -> modelAndView
                .addObject("shop", shop)
                .addObject("blocked", blockedShopService.getAll(userData.getUserId()))
                .addObject("recurring", recurringService.getAllAt(userData.getUserId(), shop)));

        List<BillGroup> sharedIn = groupService.getAllWith(userData.getUserId(), id);
        List<UUID> known = sharedIn.stream().map(BillGroup::getId).toList();
        modelAndView.addObject("sharedIn", sharedIn);
        modelAndView.addObject("groups", !GroupBillService.isBill(transaction) ? List.of()
                : groupService.getAll(userData.getUserId()).stream()
                        .filter(group -> !known.contains(group.id())).toList());

        // A card payment and its change are two entries that belong together
        if (transaction.getRoundUpOf() != null) {
            modelAndView.addObject("payment", DtoMapper.toMovement(
                    transactionService.getOwnById(transaction.getRoundUpOf(), userData.getUserId()),
                    userData.getUsername()));
        } else if (transaction.getCard() != null) {
            modelAndView.addObject("roundUp", transactionService.getRoundUpOf(transaction)
                    .map(change -> DtoMapper.toMovement(change, userData.getUsername())).orElse(null));
        }

        return modelAndView;
    }

    @PutMapping("/{id}/category")
    public String changeCategory(@PathVariable UUID id, @Valid CategoryRequest categoryRequest,
                                 BindingResult bindingResult, @AuthenticationPrincipal UserData userData,
                                 RedirectAttributes redirectAttributes) {
        return dialogForms.submit("change-category", bindingResult, redirectAttributes, "/transactions/" + id, () -> {
            User user = userService.getById(userData.getUserId());
            TransactionCategory category = categoryRequest.getCategory();

            if (categoryRequest.isAll()) {
                Dealings changed = categoryService.changeAll(user, id, category);

                return Texts.of(changed.person() ? "All payments to %s are in %s now. New ones will be, too."
                        : "All payments at %s are in %s now. New ones will be, too.",
                        changed.name(), Texts.of(category.getLabel()));
            }
            categoryService.change(user, id, category);

            return Texts.of("This payment is in %s now.", Texts.of(category.getLabel()));
        });
    }
}

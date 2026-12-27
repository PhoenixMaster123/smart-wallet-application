package app.web;

import app.CommittedChanges;
import app.group.model.GroupPerson;
import app.group.model.GroupState;
import app.group.service.GroupBillService;
import app.group.service.GroupLedger;
import app.group.service.GroupService;
import app.request.service.PaymentRequestService;
import app.security.UserData;
import app.user.model.User;
import app.user.model.UserRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The other tests of the pages run in one transaction each, in which everything can still be loaded. For a browser
 * every request is alone, so a page has to have everything when its transactions are over.
 */
@AutoConfigureMockMvc
@DisplayName("Groups, one request after the other")
public class GroupVisitTests extends CommittedChanges {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GroupService groupService;

    @Autowired
    private GroupLedger ledger;

    @Autowired
    private GroupBillService billService;

    @Autowired
    private PaymentRequestService requestService;

    private String group;

    private static UserData as(User account) {
        return new UserData(account.getId(), account.getUsername(), "", UserRole.USER, true);
    }

    /** What the next page says about it. */
    private String send(MockHttpServletRequestBuilder form, User account) throws Exception {
        MvcResult sent = mockMvc.perform(form.with(csrf()).with(user(as(account))))
                .andExpect(status().is3xxRedirection()).andReturn();
        waitForNotifications();

        return (String) sent.getFlashMap().get(DialogForms.NOTICE);
    }

    private void open(String path, User account) throws Exception {
        mockMvc.perform(get(path).with(user(as(account)))).andExpect(status().isOk());
    }

    private GroupPerson member(User person) {
        GroupState state = ledger.getState(UUID.fromString(group.substring(group.lastIndexOf('/') + 1)));
        return state.of(person.getId());
    }

    private MockHttpServletRequestBuilder bill(String amount, User payer, User... people) {
        MockHttpServletRequestBuilder form = post(group + "/bill").param("amount", amount)
                .param("description", "Dinner").param("paidBy", member(payer).member().toString());
        for (User person : people) {
            form.param("people", member(person).member().toString());
        }
        return form;
    }

    private MockHttpServletRequestBuilder settle(String how, User other, String amount, User owner) {
        return post(group + "/members/" + member(other).member() + how).param("amount", amount)
                .param("wallet", walletOf(owner).toString());
    }

    @Test
    @DisplayName("Everything that can be done in a group works for somebody who does nothing else")
    void whenEveryRequestIsAlone_thenItWorks() throws Exception {
        User anna = register("anna2026");
        User boris = register("boris99");
        User clara = register("clara_m");

        assertThat(send(post("/groups").param("name", "Vienna").param("currency", "EUR")
                .param("people", "boris99 clara_m"), anna)).isEqualTo("Vienna is ready. 2 people are invited.");
        UUID id = groupService.getAll(anna.getId()).get(0).id();
        group = "/groups/" + id;
        open("/groups", boris);

        assertThat(send(put(group + "/membership"), boris)).isEqualTo("You are in Vienna now.");
        assertThat(send(delete(group + "/invitation"), clara)).isEqualTo("You declined the invitation to Vienna.");
        assertThat(send(post(group + "/members").param("username", "clara_m"), boris))
                .isEqualTo("clara_m is invited to Vienna.");
        UUID invitation = ledger.getState(id).invited().get(0).member();
        assertThat(send(delete(group + "/members/" + invitation), anna))
                .isEqualTo("The invitation to clara_m is withdrawn.");
        assertThat(send(patch(group).param("name", "Flat"), boris)).isEqualTo("The group is called Flat now.");

        assertThat(send(bill("10", boris, anna, boris), anna)).isEqualTo("Dinner is added. Your share is €5.00.");
        open(group, boris);
        assertThat(send(settle("/settled", anna, "5", boris), boris)).isEqualTo("€5.00 from anna2026 is marked as paid.");
        UUID cash = billService.getPage(id, 1).bills().get(0).id();
        assertThat(send(delete(group + "/bills/" + cash), boris)).isEqualTo("This is no longer marked as paid.");
        assertThat(send(settle("/payment", boris, "5", anna), anna)).isNull();
        assertThat(member(anna).isEven()).isTrue();
        open(group, anna);

        send(bill("4", anna, boris), anna);
        assertThat(send(settle("/request", boris, "4", anna), anna)).isEqualTo("You requested €4.00 from boris99.");
        open(group, boris);
        UUID request = requestService.getOpen(boris.getId()).get(0).id();
        send(post("/requests/" + request + "/payment").param("wallet", walletOf(boris).toString()), boris);
        assertThat(member(boris).isEven()).isTrue();

        send(bill("6", anna, anna), anna);
        UUID coffee = billService.getPage(id, 1).bills().get(0).id();
        assertThat(send(delete(group + "/bills/" + coffee), anna)).isEqualTo("Dinner is removed.");
        assertThat(send(delete(group + "/membership"), boris)).isEqualTo("You have left Flat.");
        open(group, anna);
        assertThat(send(delete(group + "/membership"), anna)).isEqualTo("You have left Flat.");
    }
}

package app.language;

import app.budget.model.BudgetProgress;
import app.card.model.CardColour;
import app.group.model.BillKind;
import app.request.model.PaymentRequestStatus;
import app.schedule.model.Frequency;
import app.security.LoginProblem;
import app.subscription.model.SubscriptionPeriod;
import app.transaction.model.TransactionCategory;
import app.transaction.model.TransactionPeriod;
import app.transaction.model.TransactionStatus;
import app.transaction.model.TransactionType;
import app.user.model.Country;
import app.user.model.UserRole;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import org.attoparser.config.ParseConfiguration;
import org.attoparser.dom.DOMMarkupParser;
import org.attoparser.dom.Element;
import org.attoparser.dom.INestableNode;
import org.attoparser.dom.INode;
import org.attoparser.dom.Text;
import org.unbescape.html.HtmlEscape;

import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds everything that the application says: in the templates, in its code, in the rules of its forms and in the
 * labels of its enums. Each of these texts needs a translation, see {@link TranslationsUTest}.
 */
class EnglishTexts {

    private static final Path TEMPLATES = Path.of("src/main/resources/templates");

    private static final Path CODE = Path.of("src/main/java");

    /** Nothing but values, spaces and commas reads the same everywhere. Quotes, percentages and "0.00" do not. */
    private static final Pattern WORDS = Pattern.compile("[\\p{L}“%]|\\d\\.\\d");

    private static final Pattern VALUE = Pattern.compile("%(\\d\\$)?[sd]");

    /** With one of these, a template does not show what the element contains in its file. */
    private static final Set<String> REPLACED = Set.of("th:text", "th:utext", "th:insert");

    /** Unless that is what it hands over, like a page does to the frame around it. */
    private static final String OWN_CONTENT = "~{::";

    private static final List<String> ATTRIBUTES = List.of("aria-label", "placeholder", "title", "alt", "data-text");

    private static final Pattern CALL = Pattern.compile("@texts\\.(of|count|inSentence)\\(");

    private static final Pattern LITERAL = Pattern.compile("([=!]=+ )?'([^']*)'( [=!]=+)?");

    /** Methods whose results a template looks up. */
    private static final Set<String> SAID = Set.of("getOutcome", "getObstacle");

    private static final Pattern RULE = Pattern.compile("(?:message = |message\\(\\) default )\"([^\"]+)\"");

    private static final Pattern REASON = Pattern.compile("_FAILURE_REASON = \"([^\"]+)\"");

    /** Every text and where it was found first. */
    private final Map<String, String> texts = new TreeMap<>();

    static Map<String, String> ofTheApplication() throws IOException {

        EnglishTexts found = new EnglishTexts();
        found.readTemplates();
        found.readCode();
        found.readRules();
        found.readLabels();

        return found.texts;
    }

    static boolean hasWords(String text) {
        return WORDS.matcher(VALUE.matcher(text).replaceAll("")).find();
    }

    private void add(String text, Object place) {
        if (text != null && hasWords(text)) {
            texts.putIfAbsent(text, String.valueOf(place));
        }
    }

    private static List<Path> filesIn(Path folder, String ending) throws IOException {
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(file -> file.toString().endsWith(ending)).sorted().toList();
        }
    }

    /* ----------------------------------------------------------- templates */

    private void readTemplates() throws IOException {

        DOMMarkupParser parser = new DOMMarkupParser(ParseConfiguration.htmlConfiguration());

        for (Path file : filesIn(TEMPLATES, ".html")) {
            try (Reader reader = Files.newBufferedReader(file)) {
                read(parser.parse(reader), TEMPLATES.relativize(file).toString());
            } catch (org.attoparser.ParseException e) {
                throw new IllegalStateException(file.toString(), e);
            }
        }
    }

    private void read(INestableNode parent, String file) {
        for (INode node : parent.getChildren()) {
            if (node instanceof Text text) {
                add(inOneLine(HtmlEscape.unescapeHtml(text.getContent())), file + ":" + text.getLine());
            } else if (node instanceof Element element) {
                readElement(element, file);
            }
        }
    }

    private void readElement(Element element, String file) {

        Map<String, String> attributes = element.getAttributeMap();
        String place = file + ":" + element.getLine();

        attributes.values().stream().filter(Objects::nonNull)
                .forEach(value -> readExpression(HtmlEscape.unescapeHtml(value), place));

        if (Set.of("script", "style").contains(element.getElementName())
                || !attributes.getOrDefault("th:replace", OWN_CONTENT).contains(OWN_CONTENT)) {
            return;
        }
        ATTRIBUTES.stream().filter(name -> !attributes.containsKey("th:" + name)).map(attributes::get)
                .filter(Objects::nonNull).forEach(value -> add(inOneLine(HtmlEscape.unescapeHtml(value)), place));

        if (REPLACED.stream().noneMatch(attributes::containsKey)) {
            read(element, file);
        }
    }

    static String inOneLine(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }

    /** {@code ${@texts.of(card.frozen ? 'Unfreeze' : 'Freeze')}} says one of two words. */
    private void readExpression(String expression, String place) {

        Matcher call = CALL.matcher(expression);

        while (call.find()) {
            List<String> values = split(expression.substring(call.end()));
            List<String> said = call.group(1).equals("count") ? values.subList(1, 3) : values.subList(0, 1);

            said.stream().flatMap(EnglishTexts::literalsIn).forEach(text -> add(text, place));
        }
    }

    static Stream<String> literalsIn(String expression) {
        return LITERAL.matcher(expression).results()
                // Something is only compared with it
                .filter(literal -> literal.group(1) == null && literal.group(3) == null)
                .map(literal -> literal.group(2));
    }

    /** What is between the commas of a call, up to its last bracket. */
    static List<String> split(String call) {

        List<String> values = new ArrayList<>(List.of(""));
        int depth = 0;
        boolean quoted = false;

        for (char sign : call.toCharArray()) {
            quoted ^= sign == '\'';
            depth += quoted ? 0 : "([{".indexOf(sign) >= 0 ? 1 : ")]}".indexOf(sign) >= 0 ? -1 : 0;
            if (depth < 0) {
                break;
            }
            if (sign == ',' && depth == 0 && !quoted) {
                values.add("");
            } else {
                values.set(values.size() - 1, values.get(values.size() - 1) + sign);
            }
        }
        return values;
    }

    /* ---------------------------------------------------------------- code */

    private void readCode() throws IOException {

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();

        try (StandardJavaFileManager files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            JavacTask task = (JavacTask) compiler.getTask(null, files, null, List.of("-proc:none"), null,
                    files.getJavaFileObjectsFromPaths(filesIn(CODE, ".java")));
            for (CompilationUnitTree unit : task.parse()) {
                new Speech(unit).scan(unit, null);
            }
        }
    }

    /** Finds what one file says. It follows variables and parameters, but does not leave the file. */
    private class Speech extends TreeScanner<Void, Void> {

        private final String place;

        private final Map<String, List<ExpressionTree>> variables = new HashMap<>();

        private final Map<String, List<List<? extends ExpressionTree>>> calls = new HashMap<>();

        private final Map<String, String> parameters = new HashMap<>();

        Speech(CompilationUnitTree unit) {
            place = unit.getSourceFile().getName().replaceAll(".*[\\\\/]", "");
            new TreeScanner<Void, Void>() {

                @Override
                public Void visitVariable(VariableTree variable, Void nothing) {
                    remember(variable.getName().toString(), variable.getInitializer());
                    return super.visitVariable(variable, nothing);
                }

                @Override
                public Void visitAssignment(AssignmentTree assignment, Void nothing) {
                    remember(assignment.getVariable().toString(), assignment.getExpression());
                    return super.visitAssignment(assignment, nothing);
                }

                @Override
                public Void visitMethodInvocation(MethodInvocationTree call, Void nothing) {
                    calls.computeIfAbsent(call.getMethodSelect().toString(), name -> new ArrayList<>())
                            .add(call.getArguments());
                    return super.visitMethodInvocation(call, nothing);
                }

                private void remember(String name, ExpressionTree value) {
                    if (value != null) {
                        variables.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
                    }
                }
            }.scan(unit, null);
        }

        @Override
        public Void visitMethod(MethodTree method, Void nothing) {
            parameters.clear();
            for (int i = 0; i < method.getParameters().size(); i++) {
                parameters.put(method.getParameters().get(i).getName().toString(), method.getName() + " " + i);
            }
            if (SAID.contains(method.getName().toString())) {
                new TreeScanner<Void, Void>() {

                    @Override
                    public Void visitReturn(ReturnTree result, Void nothing) {
                        say(result.getExpression());
                        return null;
                    }
                }.scan(method, null);
            }
            return super.visitMethod(method, nothing);
        }

        @Override
        public Void visitMethodInvocation(MethodInvocationTree call, Void nothing) {

            List<? extends ExpressionTree> values = call.getArguments();

            switch (call.getMethodSelect().toString()) {
                case "Texts.of", "Text.of" -> say(values.get(0));
                case "Texts.in" -> say(values.get(1));
                case "Texts.count" -> values.subList(1, 3).forEach(this::say);
                default -> { }
            }
            return super.visitMethodInvocation(call, nothing);
        }

        @Override
        public Void visitNewClass(NewClassTree creation, Void nothing) {
            if (creation.getIdentifier().toString().equals("RejectedException")) {
                List<? extends ExpressionTree> values = creation.getArguments();
                say(values.get(values.size() == 1 ? 0 : 1));
            }
            return super.visitNewClass(creation, nothing);
        }

        private void say(Tree value) {
            if (value instanceof LiteralTree literal && literal.getValue() instanceof String text) {
                add(text, place);
            } else if (value instanceof ParenthesizedTree brackets) {
                say(brackets.getExpression());
            } else if (value instanceof ConditionalExpressionTree choice) {
                say(choice.getTrueExpression());
                say(choice.getFalseExpression());
            } else if (value instanceof SwitchExpressionTree choice) {
                choice.getCases().forEach(option -> sayResultOf(option.getBody()));
            } else if (value instanceof BinaryTree sum) {
                add(join(sum), place);
            } else if (value instanceof IdentifierTree name) {
                sayValuesOf(name.getName().toString());
            }
        }

        private void sayResultOf(Tree body) {
            if (body instanceof ExpressionTree) {
                say(body);
            }
            new TreeScanner<Void, Void>() {

                @Override
                public Void visitYield(YieldTree result, Void nothing) {
                    say(result.getValue());
                    return null;
                }
            }.scan(body, null);
        }

        private void sayValuesOf(String name) {
            if (parameters.containsKey(name)) {
                String[] method = parameters.get(name).split(" ");
                int index = Integer.parseInt(method[1]);
                calls.getOrDefault(method[0], List.of()).stream().filter(values -> values.size() > index)
                        .map(values -> values.get(index)).filter(value -> !value.toString().equals(name))
                        .forEach(this::say);
            } else {
                variables.getOrDefault(name, List.of()).forEach(this::say);
            }
        }

        /** Literals that are only apart because the line would be too long. */
        private String join(Tree value) {
            if (value instanceof BinaryTree sum) {
                String left = join(sum.getLeftOperand());
                String right = join(sum.getRightOperand());
                return left == null || right == null ? null : left + right;
            }
            return value instanceof LiteralTree literal ? String.valueOf(literal.getValue()) : null;
        }
    }

    /* -------------------------------------------------------------- others */

    /** What is wrong with a form, and why payments fail. */
    private void readRules() throws IOException {

        for (Path file : filesIn(CODE, ".java")) {
            String code = Files.readString(file);
            Stream.of(RULE, REASON).flatMap(pattern -> pattern.matcher(code).results())
                    .forEach(rule -> add(rule.group(1), file.getFileName()));
        }
        Properties messages = new Properties();
        try (Reader reader = Files.newBufferedReader(Path.of("src/main/resources/messages.properties"))) {
            messages.load(reader);
        }
        messages.values().forEach(message -> add(message.toString(), "messages.properties"));
    }

    private void readLabels() {

        String everything = new BudgetProgress(null, null, null, null, 1).getName();

        for (TransactionCategory category : TransactionCategory.values()) {
            label(category, category.getLabel(), category.getWording());
            label(category, category.isInternal() ? null : category.getLabel().toLowerCase(Locale.ROOT));
        }
        label(everything, everything, everything.toLowerCase(Locale.ROOT));
        for (Frequency frequency : Frequency.values()) {
            label(frequency, frequency.getLabel());
            label(frequency, frequency == Frequency.ONCE ? null : frequency.getLabel().toLowerCase(Locale.ROOT));
        }
        for (Country country : Country.values()) {
            label(country, country.name().charAt(0) + country.name().substring(1).toLowerCase(Locale.ROOT));
        }
        for (PaymentRequestStatus status : PaymentRequestStatus.values()) {
            label(status, status.getRefusal());
        }
        Stream.of(TransactionPeriod.values()).forEach(period -> label(period, period.getLabel()));
        Stream.of(TransactionStatus.values()).forEach(status -> label(status, status.getLabel()));
        Stream.of(TransactionType.values()).forEach(type -> label(type, type.getLabel()));
        Stream.of(SubscriptionPeriod.values()).forEach(period -> label(period, period.getDisplayName()));
        Stream.of(CardColour.values()).forEach(colour -> label(colour, colour.getLabel()));
        Stream.of(BillKind.values()).forEach(kind -> label(kind, kind.getLabel()));
        Stream.of(UserRole.values()).forEach(role -> label(role, role.getDisplayName()));
        Stream.of(LoginProblem.values()).forEach(problem -> label(problem, problem.getMessage()));
    }

    private void label(Object owner, String... labels) {
        for (String label : labels) {
            add(label, owner);
        }
    }
}

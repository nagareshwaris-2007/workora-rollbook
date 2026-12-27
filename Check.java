// Check.java: checks your code the way a reviewer would.
//
// javac builds it together with your code. Run it in this folder:
//
//     javac -d out -cp "lib/*" *.java
//     java -cp "out;lib/*" Check
//
// Each line says PASS or FAIL, and a FAIL line says what came back instead. Build again after every change:
// the checks run the code from your last build. They type into your methods and read what they print, and
// checks that save files use temporary files, so your own files stay as they are. You do not need to
// change this file.

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Scanner;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Properties;
import java.util.Set;
import java.util.logging.Logger;

public class Check {
    static final int SECONDS = 10;                  // the most time one check may take
    static int passed = 0;
    static int failed = 0;
    static final List<Path> temporary = new ArrayList<>();

    // ---------------------------------------------------------------- what a check can report
    static class Failed extends RuntimeException {
        Failed(String message) {
            super(message);
        }
    }

    interface Body {
        void run() throws Exception;
    }

    static void expect(boolean ok, String message) {
        if (!ok) throw new Failed(message);
    }

    // expectSame(what, expected, actual): a FAIL line that shows both values
    static void expectSame(String what, Object expected, Object actual) {
        boolean same = expected == null ? actual == null
                : expected instanceof Double && actual instanceof Double
                        ? Math.abs((Double) expected - (Double) actual) < 1e-9
                        : expected.equals(actual);
        if (!same) throw new Failed(what + " gave " + show(actual) + ", expected " + show(expected));
    }

    // expectThrows(what, kind, body): body must throw kind (or a subclass); gives back what it threw
    static <T extends Throwable> T expectThrows(String what, Class<T> kind, Body body) throws Exception {
        try {
            body.run();
        } catch (Throwable thrown) {
            if (isTodo(thrown)) throw (RuntimeException) thrown;
            if (kind.isInstance(thrown)) return kind.cast(thrown);
            throw new Failed(what + " threw " + thrown.getClass().getSimpleName() + " (" + thrown.getMessage()
                    + "), expected " + kind.getSimpleName());
        }
        throw new Failed(what + " threw nothing, expected " + kind.getSimpleName());
    }

    // ---------------------------------------------------------------- how values look in a FAIL line
    static String show(Object value) {
        if (value == null) return "null";
        if (value instanceof String) {
            String text = (String) value;
            if (text.length() > 300) text = text.substring(0, 300) + " (and more)";
            return "\"" + text.replace("\n", "\\n").replace("\t", "\\t").replace("\"", "\\\"") + "\"";
        }
        if (value instanceof Character) return "'" + value + "'";
        if (value instanceof Collection) {
            List<String> parts = new ArrayList<>();
            for (Object item : (Collection<?>) value) parts.add(show(item));
            return "[" + String.join(", ", parts) + "]";
        }
        if (value instanceof Map) {
            List<String> parts = new ArrayList<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                parts.add(show(e.getKey()) + "=" + show(e.getValue()));
            }
            return "{" + String.join(", ", parts) + "}";
        }
        return String.valueOf(value);
    }

    // ---------------------------------------------------------------- typing in and reading what is printed
    // typing("85", "92"): a Scanner that reads those lines, as if a person typed them and pressed Enter
    static Scanner typing(String... lines) {
        StringBuilder text = new StringBuilder();
        for (String line : lines) text.append(line).append('\n');
        return new Scanner(text.toString());
    }

    // A screen to print on: pass screen.out where your method takes a PrintStream, then read screen.text()
    static final class Screen {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);

        String text() {
            return bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    // A temporary file with these lines (deleted at the end), for checks that read or save files
    static Path tempFile(String suffix, String... lines) throws Exception {
        Path file = Files.createTempFile("check-temp-", suffix);
        Files.write(file, List.of(lines), StandardCharsets.UTF_8);
        temporary.add(file);
        return file;
    }

    static Path tempPath(String suffix) throws Exception {
        Path file = tempFile(suffix);
        Files.delete(file);
        return file;
    }

    // ---------------------------------------------------------------- running one check
    static boolean isTodo(Throwable thrown) {
        return thrown instanceof UnsupportedOperationException && thrown.getMessage() != null
                && thrown.getMessage().startsWith("TODO ");
    }

    static String where(Throwable thrown) {
        for (StackTraceElement frame : thrown.getStackTrace()) {
            String file = frame.getFileName();
            if (file != null && !file.equals("Check.java") && frame.getClassName().indexOf('.') < 0
                    && frame.getLineNumber() > 0) {
                return " at " + file + ":" + frame.getLineNumber();
            }
        }
        return "";
    }

    static String explain(Throwable thrown) {
        if (thrown instanceof Failed) return thrown.getMessage();
        if (isTodo(thrown)) return "not written yet: " + thrown.getMessage();
        if (thrown instanceof NoSuchElementException && String.valueOf(thrown.getMessage()).contains("No line")
                || thrown instanceof NoSuchElementException && thrown.getMessage() == null) {
            return "kept reading after the typed lines ran out" + where(thrown)
                    + ": does it ask again forever, or read one line too many?";
        }
        String message = thrown.getMessage() == null ? "" : ": " + thrown.getMessage();
        return "threw " + thrown.getClass().getSimpleName() + message + where(thrown);
    }

    static final ExecutorService worker = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task);
        thread.setDaemon(true);
        return thread;
    });

    static void check(String name, Body body) {
        Future<?> running = worker.submit(() -> {
            body.run();
            return null;
        });
        String problem = null;
        try {
            running.get(SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            running.cancel(true);
            problem = "took more than " + SECONDS + " seconds: is there a loop that never ends?";
        } catch (ExecutionException e) {
            problem = explain(e.getCause());
        } catch (InterruptedException e) {
            problem = "was stopped";
        }
        if (problem == null) {
            passed++;
            System.out.println("  PASS  " + name);
        } else {
            failed++;
            System.out.println("  FAIL  " + name);
            for (String line : problem.split("\n")) System.out.println("        " + line);
        }
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);              // 2.50, not 2,50, whatever the computer's language
        System.out.println("Checking Roll Book");
        System.out.println();
        all();
        System.out.println();
        System.out.println(passed + " of " + (passed + failed) + " checks passed.");
        for (Path file : temporary) Files.deleteIfExists(file);
        System.exit(0);
    }

    static void all() throws Exception {
        // Each check works on a new database of its own, in memory: your school.db stays as it is.
        class Db {
            static final Path FOLDER = Database.FOLDER;

            // A new, empty SQLite database in memory, opened without TODO 1.
            static Connection empty() throws Exception {
                expect(Files.exists(FOLDER.resolve("students_seed.sql")),
                        "the java_students_seed_v1 folder is not here: copy it back from the kit");
                try {
                    return DriverManager.getConnection("jdbc:sqlite::memory:");
                } catch (SQLException e) {
                    throw new Failed("the SQLite driver was not found: put sqlite-jdbc-3.54.1.0.jar in the lib folder, and "
                            + "run the checks with -cp \"out;lib/*\" (on macOS and Linux, \"out:lib/*\")");
                }
            }

            // A database with the students table and the 20 sample students, made without TODO 2.
            static Connection sample() throws Exception {
                Connection connection = empty();
                List<String> all = new ArrayList<>(Database.statements(FOLDER.resolve("schema_sqlite.sql")));
                all.addAll(Database.statements(FOLDER.resolve("students_seed.sql")));
                try (Statement statement = connection.createStatement()) {
                    for (String sql : all) {
                        statement.executeUpdate(sql);
                    }
                }
                return connection;
            }

            static int count(Connection connection) throws Exception {
                try (Statement statement = connection.createStatement();
                        ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM students")) {
                    rows.next();
                    return rows.getInt(1);
                }
            }

            static void sql(Connection connection, String sql) throws Exception {
                try (Statement statement = connection.createStatement()) {
                    statement.executeUpdate(sql);
                }
            }

            static List<String> names(List<Student> students) {
                List<String> names = new ArrayList<>();
                for (Student s : students) {
                    names.add(s.fullName());
                }
                return names;
            }

            // A student as one line, with the CGPA to 2 decimals: a database can give back 9.29 as 9.290000000000001
            static String line(Student s) {
                if (s == null) {
                    return null;
                }
                return String.format("%d, %s, %s, %s, year %d, %s, %.2f", s.id(), s.rollNo(), s.fullName(), s.course(),
                        s.studyYear(), s.email(), s.cgpa());
            }
        }

        // A driver for URLs that start with jdbc:check:. It keeps the user and password it was given, and connects
        // nowhere.
        class CheckDriver implements Driver {
            static Properties given;

            @Override
            public Connection connect(String url, Properties info) {
                if (!acceptsURL(url)) {
                    return null;
                }
                given = info;
                return (Connection) Proxy.newProxyInstance(Check.class.getClassLoader(), new Class<?>[] {Connection.class},
                        (proxy, method, args) -> method.getName().equals("isClosed") ? Boolean.FALSE : null);
            }

            @Override
            public boolean acceptsURL(String url) {
                return url != null && url.startsWith("jdbc:check:");
            }

            @Override
            public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
                return new DriverPropertyInfo[0];
            }

            @Override
            public int getMajorVersion() {
                return 1;
            }

            @Override
            public int getMinorVersion() {
                return 0;
            }

            @Override
            public boolean jdbcCompliant() {
                return false;
            }

            @Override
            public Logger getParentLogger() throws SQLFeatureNotSupportedException {
                throw new SQLFeatureNotSupportedException();
            }
        }

        // A connection that notes every SQL text given to prepareStatement, every createStatement, and every statement
        // that is not closed yet, and passes each call on to a real connection.
        class Tracked {
            final List<String> prepared = new ArrayList<>();
            final Set<Object> open = Collections.newSetFromMap(new IdentityHashMap<>());
            int plain = 0;
            final Connection connection;

            Tracked(Connection real) {
                connection = (Connection) Proxy.newProxyInstance(Check.class.getClassLoader(),
                        new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                            Object result = call(real, method, args);
                            if (method.getName().equals("createStatement")) {
                                plain++;
                            }
                            if (method.getName().equals("prepareStatement")) {
                                prepared.add((String) args[0]);
                                return watch((PreparedStatement) result);
                            }
                            return result;
                        });
            }

            PreparedStatement watch(PreparedStatement real) {
                Object[] self = new Object[1];
                self[0] = Proxy.newProxyInstance(Check.class.getClassLoader(), new Class<?>[] {PreparedStatement.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("close")) {
                                open.remove(self[0]);
                            }
                            return call(real, method, args);
                        });
                open.add(self[0]);
                return (PreparedStatement) self[0];
            }

            static Object call(Object target, Method method, Object[] args) throws Throwable {
                try {
                    return method.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }

        check("Database.statements and tableExists work as given (done for you)", () -> {
            List<String> schema = Database.statements(Db.FOLDER.resolve("schema_sqlite.sql"));
            expectSame("the number of statements in schema_sqlite.sql", 1, schema.size());
            expect(schema.get(0).startsWith("CREATE TABLE students"), "schema_sqlite.sql gave " + show(schema.get(0)));
            List<String> seed = Database.statements(Db.FOLDER.resolve("students_seed.sql"));
            expectSame("the number of statements in students_seed.sql", 20, seed.size());
            try (Connection connection = Db.empty()) {
                expectSame("tableExists before the table is made", false, Database.tableExists(connection));
                Db.sql(connection, schema.get(0));
                expectSame("tableExists after", true, Database.tableExists(connection));
            }
        });

        check("connect opens the database the URL names, with the user and password (TODO 1)", () -> {
            try (Connection connection = Database.connect("jdbc:sqlite::memory:", null, null)) {
                expect(connection != null && !connection.isClosed(), "connect gave back no open connection");
                expectSame("the database it opened", "SQLite", connection.getMetaData().getDatabaseProductName());
            }
            CheckDriver driver = new CheckDriver();
            DriverManager.registerDriver(driver);
            try {
                Database.connect("jdbc:check:school", "reviewer", "check-only").close();
                expectSame("the user the driver was given", "reviewer", CheckDriver.given.getProperty("user"));
                expectSame("the password the driver was given", "check-only", CheckDriver.given.getProperty("password"));
            } finally {
                DriverManager.deregisterDriver(driver);
            }
        });

        check("setup makes the students table and adds the 20 students, once (TODO 2)", () -> {
            try (Connection connection = Db.empty()) {
                Path schema = Db.FOLDER.resolve("schema_sqlite.sql");
                Path seed = Db.FOLDER.resolve("students_seed.sql");
                expectSame("the first setup", true, Database.setup(connection, schema, seed));
                expectSame("the students in the table", 20, Db.count(connection));
                expectSame("getAutoCommit() after setup", true, connection.getAutoCommit());
                expectSame("a second setup", false, Database.setup(connection, schema, seed));
                expectSame("the students after the second setup", 20, Db.count(connection));
            }
        });

        check("setup is all or nothing: a broken seed file leaves no table behind (TODO 2)", () -> {
            String columns = "INSERT INTO students (roll_no, full_name, course, study_year, email, cgpa) VALUES ";
            Path broken = tempFile(".sql", columns + "('WK2026101', 'Asha Menon', 'BCA', 1, 'asha.menon@example.com', 8.10);",
                    columns + "('WK2026102', NULL, 'BCA', 1, 'no.name@example.com', 7.50);");
            try (Connection connection = Db.empty()) {
                expectThrows("setup with a seed file whose second line has no name", SQLException.class,
                        () -> Database.setup(connection, Db.FOLDER.resolve("schema_sqlite.sql"), broken));
                expect(!Database.tableExists(connection), "the students table is still there after the failed setup: "
                        + "run the statements in one transaction, and call rollback() when one fails");
                expectSame("getAutoCommit() after the failed setup", true, connection.getAutoCommit());
            }
        });

        check("all gives every student, by roll number, with every column (TODO 3)", () -> {
            try (Connection connection = Db.sample()) {
                Db.sql(connection, "INSERT INTO students (roll_no, full_name, course, study_year, email, cgpa) "
                        + "VALUES ('WK2025999', 'Farah Siddiqui', 'MCA', 2, 'farah.siddiqui@example.com', 8.5)");
                List<Student> students = new StudentDao(connection).all();
                expectSame("the number of students", 21, students.size());
                expectSame("the first, by roll number", Db.line(new Student(21, "WK2025999", "Farah Siddiqui", "MCA", 2,
                        "farah.siddiqui@example.com", 8.5)), Db.line(students.get(0)));
                expectSame("the second", Db.line(new Student(1, "WK2026001", "Aarav Reddy", "B.Tech Computer Science", 1,
                        "aarav.reddy1@example.com", 9.77)), Db.line(students.get(1)));
            }
        });

        check("find gives the student with that roll number, or null (TODO 4)", () -> {
            try (Connection connection = Db.sample()) {
                StudentDao dao = new StudentDao(connection);
                expectSame("find(\"WK2026014\")", Db.line(new Student(14, "WK2026014", "Riya Khan", "B.Sc Computer Science",
                        2, "riya.khan14@example.com", 9.29)), Db.line(dao.find("WK2026014")));
                expectSame("find(\"WK2026099\")", null, dao.find("WK2026099"));
            }
        });

        check("search finds every name with that part in it, and a quote in it is only text (TODO 5)", () -> {
            try (Connection connection = Db.sample()) {
                StudentDao dao = new StudentDao(connection);
                expectSame("search(\"reddy\")", List.of("Aarav Reddy", "Ishaan Reddy"), Db.names(dao.search("reddy")));
                expectSame("search(\"Khan\")", List.of("Ananya Khan", "Riya Khan"), Db.names(dao.search("Khan")));
                expectSame("search(\"' OR '1'='1\")", List.of(), Db.names(dao.search("' OR '1'='1")));
                expectSame("search(\"Zoya\")", List.of(), Db.names(dao.search("Zoya")));
            }
        });

        check("add saves a new student and gives back the new row's number (TODO 6)", () -> {
            try (Connection connection = Db.sample()) {
                StudentDao dao = new StudentDao(connection);
                Student neha = new Student(0, "WK2026021", "Neha Varghese", "BCA", 2, "neha.varghese21@example.com", 8.4);
                expectSame("add(a new student)", 21, dao.add(neha));
                expectSame("the students in the table", 21, Db.count(connection));
                expectSame("find(\"WK2026021\") after it", Db.line(new Student(21, "WK2026021", "Neha Varghese", "BCA", 2,
                        "neha.varghese21@example.com", 8.4)), Db.line(dao.find("WK2026021")));
            }
        });

        check("add: a roll number that is taken throws SQLException, and adds nothing (TODO 6)", () -> {
            try (Connection connection = Db.sample()) {
                StudentDao dao = new StudentDao(connection);
                Student twin = new Student(0, "WK2026003", "Vihaan Nair", "BCA", 3, "another.vihaan@example.com", 7.0);
                expectThrows("add(a student whose roll number is taken)", SQLException.class, () -> dao.add(twin));
                expectSame("the students in the table", 20, Db.count(connection));
            }
        });

        check("update saves the changes for that roll number, or gives back false (TODO 7)", () -> {
            try (Connection connection = Db.sample()) {
                StudentDao dao = new StudentDao(connection);
                Student moved = new Student(14, "WK2026014", "Riya Khan", "MCA", 1, "riya.khan@example.com", 9.35);
                expectSame("update(Riya Khan, with a new course, year, email and CGPA)", true, dao.update(moved));
                expectSame("find(\"WK2026014\") after it", Db.line(moved), Db.line(dao.find("WK2026014")));
                expectSame("find(\"WK2026013\"), who was not changed", "BCA", dao.find("WK2026013").course());
                Student nobody = new Student(0, "WK2026099", "Nobody Here", "BCA", 1, "nobody@example.com", 5.0);
                expectSame("update(a roll number that is not there)", false, dao.update(nobody));
            }
        });

        check("delete takes out one student, or gives back false (TODO 8)", () -> {
            try (Connection connection = Db.sample()) {
                StudentDao dao = new StudentDao(connection);
                expectSame("delete(\"WK2026020\")", true, dao.delete("WK2026020"));
                expectSame("find(\"WK2026020\") after it", null, dao.find("WK2026020"));
                expectSame("the students in the table", 19, Db.count(connection));
                expectSame("delete(\"WK2026020\") again", false, dao.delete("WK2026020"));
            }
        });

        check("Every query is a PreparedStatement, its values set with ?, and closed (TODOs 3 to 8)", () -> {
            try (Connection real = Db.sample()) {
                Tracked tracked = new Tracked(real);
                StudentDao dao = new StudentDao(tracked.connection);
                dao.all();
                dao.find("WK2026007");
                dao.search("Iyer");
                dao.add(new Student(0, "WK2026021", "Neha Varghese", "BCA", 2, "neha.varghese21@example.com", 8.4));
                dao.update(new Student(21, "WK2026021", "Neha Varghese", "MCA", 2, "neha.varghese21@example.com", 8.6));
                dao.delete("WK2026021");
                expectSame("calls to createStatement (use prepareStatement for every query)", 0, tracked.plain);
                for (String sql : tracked.prepared) {
                    for (String value : List.of("WK2026007", "Iyer", "WK2026021", "Neha")) {
                        expect(!sql.contains(value), "a value is glued into the SQL text, not set with a ?: " + show(sql));
                    }
                }
                expectSame("statements left open (open each one in a try-with-resources)", 0, tracked.open.size());
            }
        });

        check("The menu lists, adds, searches, finds, updates and deletes (TODOs 3 to 8)", () -> {
            try (Connection connection = Db.sample()) {
                Screen screen = new Screen();
                RollBook.run(typing("1", "4", "WK2026021", "Neha Varghese", "BCA", "2", "neha.varghese21@example.com", "8.4",
                        "3", "Varghese", "2", "wk2026021", "5", "WK2026021", "", "MCA", "", "", "8.75", "6", "WK2026021", "y",
                        "0"), screen.out, new StudentDao(connection));
                String text = screen.text();
                for (String part : List.of("(20 students)", "Added WK2026021, Neha Varghese, as row 21.", "(1 student)",
                        "WK2026021  Neha Varghese", "Saved WK2026021.", "Deleted WK2026021.", "Goodbye.")) {
                    expect(text.contains(part), "the menu did not print " + show(part) + ". Run RollBook and try the same: "
                            + "1, then 4, 3, 2, 5 and 6 for one new student, then 0.");
                }
                expectSame("the students in the table at the end", 20, Db.count(connection));
            }
        });
    }
}

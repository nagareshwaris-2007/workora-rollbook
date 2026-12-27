// RollBook.java: the program, a menu over the students table. (Done: the queries are in StudentDao.java.)
//
// Build and run it in this folder, with the SQLite JDBC driver in the lib folder (on macOS and Linux, put a :
// in place of the ; in the class path):
//
//     javac -d out -cp "lib/*" *.java
//     java -cp "out;lib/*" RollBook
//
// The first run makes school.db, with the students table and the 20 sample students in it. To start again
// from the sample, quit and delete school.db.

import java.io.PrintStream;
import java.nio.file.NoSuchFileException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Scanner;

public class RollBook {
    static final String MENU = "1 List   2 Find   3 Search   4 Add   5 Update   6 Delete   0 Quit";
    static final String ROW = "%-10s %-18s %-30s %4s %5s%n";

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);             // 8.25, not 8,25, whatever the computer's language
        String url = Database.url();
        System.out.println("Roll Book: student records, made up for practice.");
        try (Connection connection = Database.connect(url, System.getenv("STUDENTS_DB_USER"),
                System.getenv("STUDENTS_DB_PASSWORD"))) {
            System.out.println("Database: " + describe(url));
            String schema = url.startsWith("jdbc:mysql:") ? "schema_mysql.sql" : "schema_sqlite.sql";
            if (Database.setup(connection, Database.FOLDER.resolve(schema),
                    Database.FOLDER.resolve("students_seed.sql"))) {
                System.out.println("Made the students table, and added the 20 sample students.");
            }
            run(new Scanner(System.in), System.out, new StudentDao(connection));
        } catch (SQLException e) {
            System.out.println("Could not open the database: " + e.getMessage());
        } catch (NoSuchFileException e) {
            System.out.println("Not found: " + e.getMessage() + ". Copy the java_students_seed_v1 folder "
                    + "back from the kit.");
        }
    }

    // Where the data is, for the first lines: the file, for SQLite. Never the user or the password.
    static String describe(String url) {
        String sqlite = "jdbc:sqlite:";
        if (url.startsWith(sqlite)) {
            return url.substring(sqlite.length()) + " (SQLite)";
        }
        return "the one STUDENTS_DB_URL names";
    }

    // The menu: shows it, reads a choice and does it, until 0 or the end of the input. A database error ends
    // only the choice it happened in.
    static void run(Scanner in, PrintStream out, StudentDao dao) {
        while (true) {
            out.println();
            out.println(MENU);
            out.print("Choose 0-6: ");
            if (!in.hasNextLine()) {
                return;
            }
            try {
                switch (in.nextLine().trim()) {
                    case "1" -> table(out, dao.all());
                    case "2" -> find(in, out, dao);
                    case "3" -> table(out, dao.search(ask(in, out, "Part of the name", 80, null)));
                    case "4" -> add(in, out, dao);
                    case "5" -> update(in, out, dao);
                    case "6" -> delete(in, out, dao);
                    case "0" -> {
                        out.println("Goodbye.");
                        return;
                    }
                    default -> out.println("Choose a number from 0 to 6.");
                }
            } catch (SQLException e) {
                out.println("Not done: the database said: " + e.getMessage());
            } catch (NoSuchElementException e) {
                return;                           // the input ended in the middle of a question
            }
        }
    }

    // Students as a table, one line each, and how many there are.
    static void table(PrintStream out, List<Student> students) {
        if (students.isEmpty()) {
            out.println("No students found.");
            return;
        }
        out.printf(ROW, "Roll no", "Name", "Course", "Year", "CGPA");
        for (Student s : students) {
            String cgpa = String.format("%.2f", s.cgpa());
            out.printf(ROW, s.rollNo(), s.fullName(), s.course(), s.studyYear(), cgpa);
        }
        out.println("(" + students.size() + (students.size() == 1 ? " student)" : " students)"));
    }

    static void find(Scanner in, PrintStream out, StudentDao dao) throws SQLException {
        Student s = known(in, out, dao);
        if (s != null) {
            out.println(s.rollNo() + "  " + s.fullName());
            out.println("  Course  " + s.course() + ", year " + s.studyYear());
            out.println("  Email   " + s.email());
            out.printf("  CGPA    %.2f%n", s.cgpa());
        }
    }

    static void add(Scanner in, PrintStream out, StudentDao dao) throws SQLException {
        String rollNo = askRollNo(in, out);
        if (dao.find(rollNo) != null) {
            out.println("Not done: " + rollNo + " is taken already. Choose 1 to see the roll numbers.");
            return;
        }
        String name = ask(in, out, "Full name", 80, null);
        String course = ask(in, out, "Course", 60, null);
        int year = askYear(in, out, null);
        String email = askEmail(in, out, null);
        double cgpa = askCgpa(in, out, null);
        int id = dao.add(new Student(0, rollNo, name, course, year, email, cgpa));
        out.println("Added " + rollNo + ", " + name + ", as row " + id + ".");
    }

    static void update(Scanner in, PrintStream out, StudentDao dao) throws SQLException {
        Student old = known(in, out, dao);
        if (old == null) {
            return;
        }
        out.println("Press Enter to keep what is in [brackets].");
        String name = ask(in, out, "Full name", 80, old.fullName());
        String course = ask(in, out, "Course", 60, old.course());
        int year = askYear(in, out, old.studyYear());
        String email = askEmail(in, out, old.email());
        double cgpa = askCgpa(in, out, old.cgpa());
        if (dao.update(new Student(old.id(), old.rollNo(), name, course, year, email, cgpa))) {
            out.println("Saved " + old.rollNo() + ".");
        } else {
            out.println("Not done: " + old.rollNo() + " is not there now.");
        }
    }

    static void delete(Scanner in, PrintStream out, StudentDao dao) throws SQLException {
        Student s = known(in, out, dao);
        if (s == null) {
            return;
        }
        out.print("Delete " + s.fullName() + " (" + s.rollNo() + ")? Type y to delete: ");
        if (!in.nextLine().trim().equalsIgnoreCase("y")) {
            out.println("Nothing deleted.");
        } else if (dao.delete(s.rollNo())) {
            out.println("Deleted " + s.rollNo() + ".");
        } else {
            out.println("Not done: " + s.rollNo() + " is not there now.");
        }
    }

    // ---------------------------------------------------------------- asking, until the answer fits
    // Asks for a roll number, and gives back that student, or null with a message when there is none.
    static Student known(Scanner in, PrintStream out, StudentDao dao) throws SQLException {
        String rollNo = askRollNo(in, out);
        Student s = dao.find(rollNo);
        if (s == null) {
            out.println("No student has the roll number " + rollNo + ". Choose 1 to see them all.");
        }
        return s;
    }

    static String askRollNo(Scanner in, PrintStream out) {
        return ask(in, out, "Roll number", 12, null).toUpperCase(Locale.ROOT);
    }

    // Asks until the answer is 1 to max characters long. keep, when it is not null, is what Enter gives back.
    static String ask(Scanner in, PrintStream out, String question, int max, String keep) {
        while (true) {
            out.print(keep == null ? question + ": " : question + " [" + keep + "]: ");
            String answer = in.nextLine().trim();
            if (answer.isEmpty() && keep != null) {
                return keep;
            }
            if (!answer.isEmpty() && answer.length() <= max) {
                return answer;
            }
            out.println("Type 1 to " + max + " characters.");
        }
    }

    static int askYear(Scanner in, PrintStream out, Integer keep) {
        while (true) {
            String answer = ask(in, out, "Year of study (1 to 5)", 2, keep == null ? null : keep.toString());
            if (answer.matches("[1-5]")) {
                return Integer.parseInt(answer);
            }
            out.println("Type a whole number from 1 to 5.");
        }
    }

    static String askEmail(Scanner in, PrintStream out, String keep) {
        while (true) {
            String answer = ask(in, out, "Email", 120, keep);
            int at = answer.indexOf('@');
            if (at > 0 && at < answer.length() - 1 && !answer.contains(" ")) {
                return answer;
            }
            out.println("Type an email address, such as name@example.com.");
        }
    }

    static double askCgpa(Scanner in, PrintStream out, Double keep) {
        while (true) {
            String shown = keep == null ? null : String.format("%.2f", keep);
            String answer = ask(in, out, "CGPA (0 to 10)", 5, shown);
            if (answer.matches("\\d{1,2}(\\.\\d{1,2})?")) {
                double cgpa = Double.parseDouble(answer);
                if (cgpa <= 10) {
                    return cgpa;
                }
            }
            out.println("Type a number from 0 to 10, with 2 decimals at most, such as 8.25.");
        }
    }
}

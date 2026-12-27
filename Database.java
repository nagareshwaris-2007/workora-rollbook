// Database.java: connecting to the database, and making the students table the first time.
//
// The program uses SQLite: the whole database is one file, school.db, in this folder, and the SQLite JDBC
// driver (one .jar file in the lib folder) is all it needs. For MySQL, set three environment variables before
// you run it, put MySQL's driver in lib too, and nothing in the code changes:
//
//     STUDENTS_DB_URL        such as jdbc:mysql://localhost:3306/school
//     STUDENTS_DB_USER       the database user
//     STUDENTS_DB_PASSWORD   that user's password: never in the code, never on GitHub

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class Database {
    public static final String DEFAULT_URL = "jdbc:sqlite:school.db";
    public static final Path FOLDER = Path.of("java_students_seed_v1");     // the task's download, unzipped

    private Database() {
    }

    // The database's URL: STUDENTS_DB_URL when it is set, otherwise SQLite's school.db. (Done.)
    static String url() {
        String url = System.getenv("STUDENTS_DB_URL");
        return url == null || url.isBlank() ? DEFAULT_URL : url;
    }

    // An open connection to the database at url. user and password are null for SQLite, which has no users.
    static Connection connect(String url, String user, String password) throws SQLException {
        // TODO 1: give back DriverManager.getConnection(url, user, password). DriverManager looks at the
        // start of the URL (jdbc:sqlite: or jdbc:mysql:) and finds the driver for it among the jars on the
        // class path. It leaves out a user or a password that is null, so the same line works for SQLite.
        return DriverManager.getConnection(url, user, password);
    }

    // Makes the students table from schema, and loads the students from seed, when there is no table yet.
    // Gives back true when it made the table, and false when the table was there already.
    static boolean setup(Connection connection, Path schema, Path seed) throws SQLException, IOException {
        if (tableExists(connection)) {
            return false;
        }
        List<String> all = new ArrayList<>(statements(schema));
        all.addAll(statements(seed));
        connection.setAutoCommit(false);

try {
    for (String sql : all) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.executeUpdate();
        }
    }
    connection.commit();
} catch (SQLException e) {
    connection.rollback();
    throw e;
} finally {
    connection.setAutoCommit(true);
}

return true;
    }

    // True when the database has a table called students. (Done.)
    static boolean tableExists(Connection connection) throws SQLException {
        try (ResultSet tables = connection.getMetaData().getTables(connection.getCatalog(), null, "students",
                new String[] {"TABLE"})) {
            return tables.next();
        }
    }

    // The SQL statements in a .sql file: its lines without the -- comment lines, cut at each ;. (Done.)
    static List<String> statements(Path file) throws IOException {
        StringBuilder text = new StringBuilder();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (!line.strip().startsWith("--")) {
                text.append(line).append('\n');
            }
        }
        List<String> statements = new ArrayList<>();
        for (String part : text.toString().split(";")) {
            if (!part.isBlank()) {
                statements.add(part.strip());
            }
        }
        return statements;
    }
}

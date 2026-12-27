# Roll Book – Student Records with JDBC

## Project Description
A Java console-based Student Records Management System using JDBC and SQLite.

## Features
- List all students
- Find a student by roll number
- Search students by name
- Add a student
- Update student details
- Delete a student

## Technologies Used
- Java (JDK 17 or later)
- JDBC
- SQLite
- SQLite JDBC Driver

## How to Run

Compile:
```bash
javac -d out -cp "lib/*" *.java
```

Run tests:
```bash
java -cp "out;lib/*" Check
```

Run application:
```bash
java -cp "out;lib/*" RollBook
```

## Database
The application uses SQLite and creates `school.db` automatically.

## Testing
All 13 checks passed successfully.

## Author
Java Development Intern – Workora
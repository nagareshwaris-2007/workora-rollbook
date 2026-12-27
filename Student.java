// Student.java: one row of the students table. (Done.)
//
// A record: Java writes its constructor, its getters (rollNo(), fullName() and the rest), equals and
// toString. id is the row's number, which the database gives each new row: it is 0 for a student not saved
// yet.

public record Student(int id, String rollNo, String fullName, String course, int studyYear, String email,
        double cgpa) {
}

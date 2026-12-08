package medipharm.models;

public class Patient {
    private final long id;
    private final String patientNumber, fullName, phone, sex, allergies, notes;
    private final Integer age;

    public Patient(int id, String patientNumber, String fullName, String phone,
                   Integer age, String sex, String allergies, String notes) {
        this((long) id, patientNumber, fullName, phone, age, sex, allergies, notes);
    }

    public Patient(long id, String patientNumber, String fullName, String phone,
                   Integer age, String sex, String allergies, String notes) {
        this.id = id;
        this.patientNumber = patientNumber;
        this.fullName = fullName;
        this.phone = phone;
        this.age = age;
        this.sex = sex;
        this.allergies = allergies;
        this.notes = notes;
    }

    public long getId() { return id; }
    public String getPatientNumber() { return patientNumber; }
    public String getFullName() { return fullName; }
    public String getPhone() { return phone; }
    public Integer getAge() { return age; }
    public String getSex() { return sex; }
    public String getAllergies() { return allergies; }
    public String getNotes() { return notes; }

    @Override public String toString() {
        return fullName + (patientNumber == null ? "" : " (" + patientNumber + ")");
    }
}

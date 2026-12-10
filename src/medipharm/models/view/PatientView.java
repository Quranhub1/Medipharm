package medipharm.models.view;

/** Immutable patient-list projection; clinical notes and allergy details are intentionally excluded. */
public record PatientView(long id, String patientNumber, String fullName, String phone,
                          Integer age, String sex) { }

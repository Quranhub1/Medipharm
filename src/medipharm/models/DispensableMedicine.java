package medipharm.models;

/**
 * A medicine product presented once on the dispensing screen, aggregating
 * available, unexpired stock across its individual batch records.
 *
 * The id points to the earliest-expiring eligible batch and is used only as
 * a stable product identity when the dispensing service performs its own
 * transactional FEFO allocation.
 */
public record DispensableMedicine(
        int id,
        String name,
        String strength,
        String dosageForm,
        int availableStock,
        String nextExpiry
) {
    @Override
    public String toString() {
        StringBuilder label = new StringBuilder(name == null || name.isBlank()
                ? "Unspecified medicine" : name);
        if (strength != null && !strength.isBlank()) label.append(" ").append(strength);
        if (dosageForm != null && !dosageForm.isBlank()) label.append(" · ").append(dosageForm);
        label.append(" · Available ").append(availableStock);
        if (nextExpiry != null && !nextExpiry.isBlank()) label.append(" · FEFO ").append(nextExpiry);
        return label.toString();
    }
}

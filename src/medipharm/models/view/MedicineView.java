package medipharm.models.view;

/** Immutable inventory projection for tables and read-only UI consumers. */
public record MedicineView(int id, String name, String strength, String dosageForm,
                           String batch, String expiry, int stock, long sellingPriceCents,
                           long costPriceCents, String barcode, String category) { }

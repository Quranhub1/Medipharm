package medipharm.models;

import java.util.Locale;

public class Medicine {
    private int id;
    private String name, strength, voucher, batch, expiry, entryDate;
    private long priceCents; // stored in cents to avoid floating-point money errors
    private int stock;

    public Medicine() {}

    public Medicine(int id, String name, String strength, long priceCents, int stock,
                    String voucher, String batch, String expiry, String entryDate) {
        this.id = id;
        this.name = name;
        this.strength = strength;
        this.priceCents = priceCents;
        this.stock = stock;
        this.voucher = voucher;
        this.batch = batch;
        this.expiry = expiry;
        this.entryDate = entryDate;
    }

    public int getId() {
        return id;
    }

    public void setId(int v) {
        id = v;
    }

    public String getName() {
        return name;
    }

    public void setName(String v) {
        name = v;
    }

    public String getStrength() {
        return strength;
    }

    public void setStrength(String v) {
        strength = v;
    }

    /** Price in cents (integer). Preferred over getPrice(). */
    public long getPriceCents() {
        return priceCents;
    }

    public void setPriceCents(long v) {
        priceCents = v;
    }

    @Deprecated
    public double getPrice() {
        return priceCents / 100.0;
    }

    @Deprecated
    public void setPrice(double v) {
        setPriceCents(Math.round(v * 100));
    }

    public String getPriceFormatted() {
        return String.format(Locale.ROOT, "$%.2f", priceCents / 100.0);
    }

    /** Parse a user-entered price string (e.g. "12.50") into cents. */
    public static long parseCents(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Price is required");
        }
        return Math.round(Double.parseDouble(text.trim()) * 100);
    }

    public int getStock() {
        return stock;
    }

    public void setStock(int v) {
        stock = v;
    }

    public String getVoucher() {
        return voucher;
    }

    public void setVoucher(String v) {
        voucher = v;
    }

    public String getBatch() {
        return batch;
    }

    public void setBatch(String v) {
        batch = v;
    }

    public String getExpiry() {
        return expiry;
    }

    public void setExpiry(String v) {
        expiry = v;
    }

    public String getEntryDate() {
        return entryDate;
    }

    public void setEntryDate(String v) {
        entryDate = v;
    }

    @Override
    public String toString() {
        return name + (strength == null || strength.isBlank() ? "" : " " + strength) + " [" + batch + "]";
    }
}

package medipharm.services;

import medipharm.config.Database;
import medipharm.models.SaleLine;
import medipharm.models.User;
import medipharm.services.PharmacyBrandingService;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class SalesService {
    private SalesService(){}
    public record CartTotals(double subtotal,double total,double change) {}

    public static SaleLine addCartLine(medipharm.models.Medicine medicine,String quantityText,int existingQuantity) {
        if(medicine==null)throw new IllegalArgumentException("Select a medicine from the search results.");
        int quantity;
        try{quantity=Integer.parseInt(quantityText==null?"":quantityText.trim());}
        catch(NumberFormatException error){throw new IllegalArgumentException("Quantity must be a whole number greater than zero.");}
        if(quantity<=0)throw new IllegalArgumentException("Quantity must be positive.");
        int combined;
        try{combined=Math.addExact(existingQuantity,quantity);}
        catch(ArithmeticException error){throw new IllegalArgumentException("Requested quantity is too large.");}
        if(combined>medicine.getStock())
            throw new IllegalArgumentException("Requested quantity exceeds available stock ("+medicine.getStock()+").");
        return new SaleLine(medicine.getId(),medicine.getName(),medicine.getStrength(),medicine.getBatch(),combined,medicine.getPrice());
    }

    /**
     * Builds a POS cart line against a medicine product while validating the
     * requested quantity against all eligible batches, not only the selected row.
     */
    public static SaleLine addFefoCartLine(medipharm.models.Medicine medicine,
                                           String quantityText, int existingQuantity) throws SQLException {
        if (medicine == null) throw new IllegalArgumentException("Select a medicine from the search results.");
        int quantity;
        try { quantity = Integer.parseInt(quantityText == null ? "" : quantityText.trim()); }
        catch (NumberFormatException error) {
            throw new IllegalArgumentException("Quantity must be a whole number greater than zero.");
        }
        if (quantity <= 0) throw new IllegalArgumentException("Quantity must be positive.");
        int combined;
        try { combined = Math.addExact(existingQuantity, quantity); }
        catch (ArithmeticException error) { throw new IllegalArgumentException("Requested quantity is too large."); }
        SaleLine requested = new SaleLine(medicine.getId(), medicine.getName(), medicine.getStrength(),
                medicine.getBatch(), combined, medicine.getPrice());
        List<SaleLine> previewAllocation = allocateCartFEFO(List.of(requested));
        long lineTotalCents = 0L;
        for (SaleLine allocation : previewAllocation) {
            lineTotalCents = Math.addExact(lineTotalCents, Math.multiplyExact(
                    medipharm.util.Money.toMinorUnits(allocation.getUnitPrice()),
                    (long) allocation.getQuantity()));
        }
        double weightedUnitPrice = medipharm.util.Money.fromMinorUnits(
                Math.round((double) lineTotalCents / combined));
        return new SaleLine(medicine.getId(), medicine.getName(), medicine.getStrength(),
                medicine.getBatch(), combined, weightedUnitPrice, lineTotalCents);
    }

    /** Returns whether two inventory batch rows represent the same medicine product. */
    public static boolean sameFefoProduct(int firstMedicineId, int secondMedicineId) throws SQLException {
        if (firstMedicineId == secondMedicineId) return true;
        String sql = "SELECT name,strength,dosage_form FROM medicines WHERE id IN (?,?) ORDER BY id";
        List<String> keys = new ArrayList<>();
        try (Connection c = Database.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, firstMedicineId);
            p.setInt(2, secondMedicineId);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) keys.add(Objects.toString(r.getString(1), "").trim().toLowerCase(Locale.ROOT)
                        + "\u001f" + Objects.toString(r.getString(2), "").trim().toLowerCase(Locale.ROOT)
                        + "\u001f" + Objects.toString(r.getString(3), "").trim().toLowerCase(Locale.ROOT));
            }
        }
        return keys.size() == 2 && keys.get(0).equals(keys.get(1));
    }

    /**
     * Expands product-level cart lines into exact batch lines, using earliest
     * expiry first. Checkout then deducts these exact rows inside its own
     * transaction and rejects the whole sale if stock changed in the meantime.
     */
    public static List<SaleLine> allocateCartFEFO(List<SaleLine> cart) throws SQLException {
        if (cart == null || cart.isEmpty()) throw new IllegalArgumentException("The cart is empty.");
        List<SaleLine> allocated = new ArrayList<>();
        try (Connection c = Database.getConnection()) {
            for (SaleLine line : cart) {
                if (line == null || line.getQuantity() <= 0)
                    throw new IllegalArgumentException("Every cart quantity must be greater than zero.");
                String name, strength, dosageForm;
                try (PreparedStatement p = c.prepareStatement(
                        "SELECT name,strength,dosage_form FROM medicines WHERE id=? AND deleted_at IS NULL")) {
                    p.setInt(1, line.getMedicineId());
                    try (ResultSet r = p.executeQuery()) {
                        if (!r.next()) throw new IllegalArgumentException("A cart medicine no longer exists. Remove it and retry.");
                        name = r.getString("name");
                        strength = r.getString("strength");
                        dosageForm = r.getString("dosage_form");
                    }
                }

                String sql = "SELECT id,name,strength,batch,stock,price_cents,expiry FROM medicines "
                        + "WHERE deleted_at IS NULL AND name=? COLLATE NOCASE "
                        + "AND COALESCE(strength,'')=? COLLATE NOCASE "
                        + "AND COALESCE(dosage_form,'')=? COLLATE NOCASE "
                        + "AND stock>0 AND expiry IS NOT NULL AND date(expiry)>=date('now') "
                        + "ORDER BY date(expiry),batch COLLATE NOCASE,id";
                int remaining = line.getQuantity();
                try (PreparedStatement p = c.prepareStatement(sql)) {
                    p.setString(1, name);
                    p.setString(2, strength == null ? "" : strength.trim());
                    p.setString(3, dosageForm == null ? "" : dosageForm.trim());
                    try (ResultSet r = p.executeQuery()) {
                        while (r.next() && remaining > 0) {
                            int allocatedQuantity = Math.min(remaining, r.getInt("stock"));
                            allocated.add(new SaleLine(r.getInt("id"), r.getString("name"),
                                    r.getString("strength"), r.getString("batch"), allocatedQuantity,
                                    medipharm.util.Money.fromMinorUnits(r.getLong("price_cents"))));
                            remaining -= allocatedQuantity;
                        }
                    }
                }
                if (remaining > 0) {
                    int available = line.getQuantity() - remaining;
                    throw new IllegalArgumentException("Insufficient unexpired stock for "
                            + line.getMedicineName() + ". Available: " + available
                            + " unit(s); requested: " + line.getQuantity()
                            + ". Expired and undated batches are excluded.");
                }
            }
        }
        return List.copyOf(allocated);
    }

    /** Calculates POS totals using the actual batch prices selected by FEFO. */
    public static CartTotals previewFefoTotals(List<SaleLine> cart, String discountText,
                                                String paidText) throws SQLException {
        if (cart == null || cart.isEmpty()) return previewTotals(cart, discountText, paidText);
        List<SaleLine> allocation = allocateCartFEFO(cart);
        long subtotalCents = 0L;
        for (SaleLine line : allocation) {
            long unit = medipharm.util.Money.toMinorUnits(line.getUnitPrice());
            subtotalCents = Math.addExact(subtotalCents,
                    Math.multiplyExact(unit, (long) line.getQuantity()));
        }
        long discountCents = medipharm.util.Money.toMinorUnits(parseAmount(discountText, "Discount"));
        long paidCents = medipharm.util.Money.toMinorUnits(parseAmount(paidText, "Amount paid"));
        long totalCents = Math.max(0L, subtotalCents - discountCents);
        long changeCents = Math.max(0L, paidCents - totalCents);
        return new CartTotals(medipharm.util.Money.fromMinorUnits(subtotalCents),
                medipharm.util.Money.fromMinorUnits(totalCents),
                medipharm.util.Money.fromMinorUnits(changeCents));
    }

    public static double parseAmount(String value,String field) {
        if(value==null||value.isBlank())return 0.0;
        long cents=medipharm.util.Money.toMinorUnits(value);
        if(cents<0)throw new IllegalArgumentException(field+" must be a non-negative amount.");
        return medipharm.util.Money.fromMinorUnits(cents);
    }

    public static CartTotals previewTotals(List<SaleLine> cart,String discountText,String paidText) {
        long subtotalCents=0;
        if(cart!=null)for(SaleLine line:cart){
            long unit=medipharm.util.Money.toMinorUnits(line.getUnitPrice());
            subtotalCents=Math.addExact(subtotalCents,Math.multiplyExact(unit,(long)line.getQuantity()));
        }
        long discountCents=medipharm.util.Money.toMinorUnits(parseAmount(discountText,"Discount"));
        long paidCents=medipharm.util.Money.toMinorUnits(parseAmount(paidText,"Amount paid"));
        long totalCents=Math.max(0,subtotalCents-discountCents);
        long changeCents=Math.max(0,paidCents-totalCents);
        return new CartTotals(medipharm.util.Money.fromMinorUnits(subtotalCents),
                medipharm.util.Money.fromMinorUnits(totalCents),medipharm.util.Money.fromMinorUnits(changeCents));
    }

    public record CheckoutResult(long saleId,String receiptNo,double subtotal,double discount,double total,double paid,double change){}
    public record SaleRecord(long id,String receiptNo,String cashier,double total,String paymentMethod,String status,String createdAt){}
    /** Gross-profit figures include only transactions whose every line has a captured unit cost. */
    public record ProfitSummary(double salesRevenue,double salesCostOfGoods,double salesGrossProfit,long salesUncostedTransactions,double salesUncostedRevenue,double dispensingRevenue,double dispensingCostOfGoods,double dispensingGrossProfit,long dispensingUncostedTransactions,double dispensingUncostedRevenue) {
        public double totalRevenue(){return salesRevenue+dispensingRevenue;}
        public double knownGrossProfit(){return salesGrossProfit+dispensingGrossProfit;}
        public long uncostedTransactions(){return salesUncostedTransactions+dispensingUncostedTransactions;}
        public double uncostedRevenue(){return salesUncostedRevenue+dispensingUncostedRevenue;}
    }
    public static CheckoutResult checkout(User cashier,List<SaleLine> cart,double discount,double amountPaid,String paymentMethod)throws SQLException{
        if(cashier==null||!cashier.active)throw new IllegalArgumentException("An active cashier session is required.");
        if(cart==null||cart.isEmpty())throw new IllegalArgumentException("The cart is empty.");
        if(paymentMethod==null||paymentMethod.isBlank())throw new IllegalArgumentException("Select a payment method.");
        long discountCents=medipharm.util.Money.toMinorUnits(discount);
        long paidCents=medipharm.util.Money.toMinorUnits(amountPaid);
        if(discountCents<0||paidCents<0)throw new IllegalArgumentException("Discount and amount paid cannot be negative.");
        try(Connection c=Database.getConnection()){
            c.setAutoCommit(false);
            try{
                long subtotalCents=0;
                Map<Integer,Long> unitCosts=new HashMap<>();
                for(SaleLine line:cart){
                    if(line.getQuantity()<=0)throw new IllegalArgumentException("Item quantity must be positive.");
                    try(PreparedStatement p=c.prepareStatement("SELECT name,strength,batch,price_cents,stock,expiry,cost_price_cents FROM medicines WHERE id=? AND deleted_at IS NULL")){
                        p.setInt(1,line.getMedicineId());try(ResultSet r=p.executeQuery()){
                            if(!r.next())throw new SQLException("A cart medicine no longer exists.");
                            if(r.getInt("stock")<line.getQuantity())throw new SQLException("Insufficient stock for "+r.getString("name")+". Available: "+r.getInt("stock"));
                            String expiry=r.getString("expiry");
                            if(expiry!=null&&!expiry.isBlank()&&LocalDate.parse(expiry.length()>=10?expiry.substring(0,10):expiry).isBefore(LocalDate.now()))
                                throw new SQLException("Expired stock cannot be sold: "+r.getString("name")+" (batch "+r.getString("batch")+")");
                            long lineTotal=Math.multiplyExact(r.getLong("price_cents"),(long)line.getQuantity());
                            subtotalCents=Math.addExact(subtotalCents,lineTotal);
                            long unitCost=r.getLong("cost_price_cents");
                            unitCosts.put(line.getMedicineId(),unitCost>0?unitCost:null);
                        }
                    }
                }
                if(discountCents>subtotalCents)throw new IllegalArgumentException("Discount cannot exceed the subtotal.");
                long totalCents=subtotalCents-discountCents;
                if(paidCents<totalCents)throw new IllegalArgumentException("Amount paid is less than the total.");
                long changeCents=paidCents-totalCents;
                String receipt="MP-"+LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)+"-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(Locale.ROOT);
                long id;
                try(PreparedStatement p=c.prepareStatement("INSERT INTO sales(receipt_no,cashier_user_id,cashier_username,subtotal,discount,total,amount_paid,change_due,payment_method,status,subtotal_cents,discount_cents,total_cents,amount_paid_cents,change_due_cents) VALUES(?,?,?,?,?,?,?,?,?,'COMPLETED',?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)){
                    p.setString(1,receipt);p.setInt(2,cashier.id);p.setString(3,cashier.username);
                    p.setDouble(4,medipharm.util.Money.fromMinorUnits(subtotalCents));
                    p.setDouble(5,medipharm.util.Money.fromMinorUnits(discountCents));
                    p.setDouble(6,medipharm.util.Money.fromMinorUnits(totalCents));
                    p.setDouble(7,medipharm.util.Money.fromMinorUnits(paidCents));
                    p.setDouble(8,medipharm.util.Money.fromMinorUnits(changeCents));p.setString(9,paymentMethod);
                    p.setLong(10,subtotalCents);p.setLong(11,discountCents);p.setLong(12,totalCents);p.setLong(13,paidCents);p.setLong(14,changeCents);
                    p.executeUpdate();try(ResultSet k=p.getGeneratedKeys()){if(!k.next())throw new SQLException("Could not create sale record.");id=k.getLong(1);}
                }
                for(SaleLine line:cart){
                    String name,strength,batch;long priceCents;
                    try(PreparedStatement p=c.prepareStatement("SELECT name,strength,batch,price_cents FROM medicines WHERE id=? AND deleted_at IS NULL")){
                        p.setInt(1,line.getMedicineId());try(ResultSet r=p.executeQuery()){
                            if(!r.next())throw new SQLException("Medicine not found.");
                            name=r.getString(1);strength=r.getString(2);batch=r.getString(3);priceCents=r.getLong(4);
                        }
                    }
                    try(PreparedStatement p=c.prepareStatement("UPDATE medicines SET stock=stock-? WHERE id=? AND stock>=? AND deleted_at IS NULL")){
                        p.setInt(1,line.getQuantity());p.setInt(2,line.getMedicineId());p.setInt(3,line.getQuantity());
                        if(p.executeUpdate()!=1)throw new SQLException("Stock changed during checkout. Refresh and retry.");
                    }
                    long lineTotalCents=Math.multiplyExact(priceCents,(long)line.getQuantity());
                    try(PreparedStatement p=c.prepareStatement("INSERT INTO sale_items(sale_id,medicine_id,medicine_name,strength,batch,quantity,unit_price,line_total,unit_cost,unit_price_cents,line_total_cents,unit_cost_cents) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)")){
                        p.setLong(1,id);p.setInt(2,line.getMedicineId());p.setString(3,name);p.setString(4,strength);p.setString(5,batch);p.setInt(6,line.getQuantity());
                        p.setDouble(7,medipharm.util.Money.fromMinorUnits(priceCents));
                        p.setDouble(8,medipharm.util.Money.fromMinorUnits(lineTotalCents));
                        Long unitCost=unitCosts.get(line.getMedicineId());
                        if(unitCost==null){p.setNull(9,Types.REAL);p.setNull(12,Types.INTEGER);}
                        else{p.setDouble(9,medipharm.util.Money.fromMinorUnits(unitCost));p.setLong(12,unitCost);}
                        p.setLong(10,priceCents);p.setLong(11,lineTotalCents);p.executeUpdate();
                    }
                }
                try(PreparedStatement p=c.prepareStatement("INSERT INTO sale_payments(sale_id,payment_method,amount,amount_cents) VALUES(?,?,?,?)")){
                    p.setLong(1,id);p.setString(2,paymentMethod);p.setDouble(3,medipharm.util.Money.fromMinorUnits(totalCents));p.setLong(4,totalCents);p.executeUpdate();
                }
                audit(c,cashier.username,"POS_SALE","sale_id="+id+"; receipt="+receipt+"; total_cents="+totalCents);
                c.commit();
                return new CheckoutResult(id,receipt,medipharm.util.Money.fromMinorUnits(subtotalCents),
                        medipharm.util.Money.fromMinorUnits(discountCents),medipharm.util.Money.fromMinorUnits(totalCents),
                        medipharm.util.Money.fromMinorUnits(paidCents),medipharm.util.Money.fromMinorUnits(changeCents));
            }catch(Exception e){
                try{c.rollback();}catch(SQLException rollback){e.addSuppressed(rollback);}
                if(e instanceof SQLException se)throw se;
                if(e instanceof RuntimeException re)throw re;
                throw new SQLException("Checkout failed.",e);
            }
        }
    }
    public static List<SaleRecord> salesBetween(LocalDate from,LocalDate to)throws SQLException{
        List<SaleRecord> out=new ArrayList<>();String sql="SELECT id,receipt_no,cashier_username,total_cents,payment_method,status,created_at FROM sales WHERE date(created_at)>=date(?) AND date(created_at)<=date(?) ORDER BY created_at DESC";
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setString(1,from.toString());p.setString(2,to.toString());try(ResultSet r=p.executeQuery()){while(r.next())out.add(new SaleRecord(r.getLong(1),r.getString(2),r.getString(3),medipharm.util.Money.fromMinorUnits(r.getLong(4)),r.getString(5),r.getString(6),r.getString(7)));}}return out;
    }
    public static String receipt(long id)throws SQLException{
        String receiptNo, cashier, createdAt, paymentMethod;
        double subtotal, discount, total, amountPaid, changeDue;
        StringBuilder rows = new StringBuilder();
        try (Connection c = Database.getConnection();
             PreparedStatement header = c.prepareStatement(
                     "SELECT receipt_no,cashier_username,subtotal_cents,discount_cents,total_cents,amount_paid_cents,change_due_cents,payment_method,created_at FROM sales WHERE id=?")) {
            header.setLong(1, id);
            try (ResultSet r = header.executeQuery()) {
                if (!r.next()) throw new SQLException("Receipt not found.");
                receiptNo = r.getString("receipt_no");
                cashier = r.getString("cashier_username");
                subtotal = medipharm.util.Money.fromMinorUnits(r.getLong("subtotal_cents"));
                discount = medipharm.util.Money.fromMinorUnits(r.getLong("discount_cents"));
                total = medipharm.util.Money.fromMinorUnits(r.getLong("total_cents"));
                amountPaid = medipharm.util.Money.fromMinorUnits(r.getLong("amount_paid_cents"));
                changeDue = medipharm.util.Money.fromMinorUnits(r.getLong("change_due_cents"));
                paymentMethod = r.getString("payment_method");
                createdAt = r.getString("created_at");
            }
            try (PreparedStatement items = c.prepareStatement(
                    "SELECT medicine_name,strength,batch,quantity,unit_price_cents,line_total_cents FROM sale_items WHERE sale_id=? ORDER BY id")) {
                items.setLong(1, id);
                try (ResultSet r = items.executeQuery()) {
                    while (r.next()) {
                        String name = escapeHtml(r.getString("medicine_name"));
                        String strength = escapeHtml(Objects.toString(r.getString("strength"), ""));
                        String batch = escapeHtml(Objects.toString(r.getString("batch"), ""));
                        rows.append("<tr>")
                                .append("<td><strong>").append(name).append("</strong>")
                                .append(strength.isBlank() ? "" : "<div class='muted'>" + strength + "</div>")
                                .append(batch.isBlank() ? "" : "<div class='muted'>Batch: " + batch + "</div>")
                                .append("</td><td class='number'>").append(r.getInt("quantity"))
                                .append("</td><td class='number'>").append(fmt(medipharm.util.Money.fromMinorUnits(r.getLong("unit_price_cents"))))
                                .append("</td><td class='number'>").append(fmt(medipharm.util.Money.fromMinorUnits(r.getLong("line_total_cents"))))
                                .append("</td></tr>");
                    }
                }
            }
        }

        PharmacyBrandingService.Branding branding = PharmacyBrandingService.getBranding();
        String logo = branding.logoDataUri();
        String logoMarkup = logo.isBlank()
                ? "<div class='brand-mark'>P</div>"
                : "<img class='logo' src='" + logo + "' alt='" + escapeHtml(branding.pharmacyName()) + " logo'>";
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>@@PHARMACY_NAME@@ Receipt @@RECEIPT_NO@@</title>
                  <style>
                    @page { size: A4; margin: 14mm; }
                    * { box-sizing: border-box; }
                    body { margin: 0; padding: 24px; background: #eef2f7; color: #172b4d; font-family: Arial, Helvetica, sans-serif; }
                    .receipt { max-width: 720px; margin: 0 auto; padding: 34px 38px; background: #fff; border: 1px solid #e1e7ef; border-radius: 12px; }
                    .header { display: flex; align-items: center; gap: 16px; padding-bottom: 22px; border-bottom: 3px solid #145da0; }
                    .logo { width: 94px; height: 70px; object-fit: contain; }
                    .brand-mark { width: 66px; height: 66px; display: grid; place-items: center; border-radius: 14px; background: #145da0; color: white; font-size: 38px; font-weight: 800; }
                    h1 { margin: 0; color: #145da0; font-size: 25px; letter-spacing: 2px; }
                    .tagline { margin-top: 5px; color: #64748b; font-size: 11px; letter-spacing: 1.6px; }
                    .receipt-title { margin: 22px 0 14px; text-align: center; font-size: 15px; font-weight: 700; letter-spacing: 1.5px; }
                    .meta { display: grid; grid-template-columns: 1fr 1fr; gap: 9px 24px; padding: 14px 16px; background: #f5f8fc; border-radius: 8px; font-size: 12px; }
                    .meta span { color: #64748b; }
                    .meta strong { display: block; margin-top: 3px; color: #172b4d; overflow-wrap: anywhere; }
                    table { width: 100%; margin-top: 22px; border-collapse: collapse; font-size: 12px; }
                    th { padding: 11px 8px; background: #145da0; color: white; text-align: left; }
                    td { padding: 12px 8px; border-bottom: 1px solid #e8edf3; vertical-align: top; }
                    .number { text-align: right; white-space: nowrap; }
                    .muted { margin-top: 3px; color: #718096; font-size: 10px; }
                    .totals { width: 290px; max-width: 100%; margin: 18px 0 0 auto; font-size: 12px; }
                    .total-row { display: flex; justify-content: space-between; gap: 20px; padding: 6px 0; }
                    .grand-total { margin-top: 5px; padding: 12px 10px; background: #eaf2fb; color: #145da0; font-size: 16px; font-weight: 800; border-radius: 6px; }
                    .payment { margin-top: 18px; padding-top: 13px; border-top: 1px dashed #cbd5e1; font-size: 12px; }
                    .footer { margin-top: 28px; padding-top: 16px; border-top: 1px solid #e8edf3; text-align: center; color: #64748b; font-size: 11px; line-height: 1.7; }
                    @media print { body { padding: 0; background: white; } .receipt { max-width: none; padding: 0; border: 0; border-radius: 0; } }
                  </style>
                </head>
                <body>
                  <main class="receipt">
                    <header class="header">
                      @@LOGO_MARKUP@@
                      <div><h1>@@PHARMACY_NAME@@</h1><div class="tagline">@@PHARMACY_MOTTO@@</div></div>
                    </header>
                    <div class="receipt-title">SALES RECEIPT</div>
                    <section class="meta">
                      <div><span>Receipt number</span><strong>@@RECEIPT_NO@@</strong></div>
                      <div><span>Date and time</span><strong>@@CREATED_AT@@</strong></div>
                      <div><span>Cashier</span><strong>@@CASHIER@@</strong></div>
                      <div><span>Payment method</span><strong>@@PAYMENT_METHOD@@</strong></div>
                    </section>
                    <table>
                      <thead><tr><th>Medicine / Description</th><th class="number">Qty</th><th class="number">Unit price</th><th class="number">Amount</th></tr></thead>
                      <tbody>@@ITEM_ROWS@@</tbody>
                    </table>
                    <section class="totals">
                      <div class="total-row"><span>Subtotal</span><strong>@@SUBTOTAL@@</strong></div>
                      <div class="total-row"><span>Discount</span><strong>@@DISCOUNT@@</strong></div>
                      <div class="total-row grand-total"><span>TOTAL</span><strong>@@TOTAL@@</strong></div>
                    </section>
                    <section class="payment">
                      <div class="total-row"><span>Amount paid</span><strong>@@AMOUNT_PAID@@</strong></div>
                      <div class="total-row"><span>Change due</span><strong>@@CHANGE_DUE@@</strong></div>
                    </section>
                    <footer class="footer"><strong>Thank you for choosing @@PHARMACY_NAME@@.</strong><br>Please keep this receipt for your records.<br>Medicines should be used as directed by a qualified healthcare professional.</footer>
                  </main>
                </body>
                </html>
                """
                .replace("@@RECEIPT_NO@@", escapeHtml(receiptNo))
                .replace("@@PHARMACY_NAME@@", escapeHtml(branding.pharmacyName()))
                .replace("@@PHARMACY_MOTTO@@", escapeHtml(branding.motto()))
                .replace("@@LOGO_MARKUP@@", logoMarkup)
                .replace("@@CREATED_AT@@", escapeHtml(createdAt))
                .replace("@@CASHIER@@", escapeHtml(cashier))
                .replace("@@PAYMENT_METHOD@@", escapeHtml(paymentMethod))
                .replace("@@ITEM_ROWS@@", rows.toString())
                .replace("@@SUBTOTAL@@", fmt(subtotal))
                .replace("@@DISCOUNT@@", fmt(discount))
                .replace("@@TOTAL@@", fmt(total))
                .replace("@@AMOUNT_PAID@@", fmt(amountPaid))
                .replace("@@CHANGE_DUE@@", fmt(changeDue));
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%,.2f", value);
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
    /** Calculates gross profit from immutable unit-cost snapshots; incomplete transactions are excluded. */
    /** Calculates gross profit from immutable unit-cost snapshots using integer cents. */
    public static ProfitSummary profitSummary(LocalDate from,LocalDate to)throws SQLException{
        if(from==null||to==null||to.isBefore(from))throw new IllegalArgumentException("A valid report date range is required.");
        String salesSql="""
            WITH sale_costs AS (
              SELECT s.id,s.total_cents,COUNT(si.id) item_count,
                     SUM(CASE WHEN si.unit_cost_cents IS NULL THEN 1 ELSE 0 END) uncosted_lines,
                     SUM(CASE WHEN si.unit_cost_cents IS NOT NULL THEN si.quantity*si.unit_cost_cents ELSE 0 END) cogs_cents
              FROM sales s LEFT JOIN sale_items si ON si.sale_id=s.id
              WHERE s.status='COMPLETED' AND date(s.created_at) BETWEEN date(?) AND date(?)
              GROUP BY s.id,s.total_cents
            )
            SELECT COALESCE(SUM(total_cents),0) revenue_cents,
                   COALESCE(SUM(CASE WHEN item_count>0 AND uncosted_lines=0 THEN cogs_cents ELSE 0 END),0) costed_cogs_cents,
                   COALESCE(SUM(CASE WHEN item_count>0 AND uncosted_lines=0 THEN total_cents ELSE 0 END),0) costed_revenue_cents,
                   COALESCE(SUM(CASE WHEN item_count=0 OR uncosted_lines>0 THEN 1 ELSE 0 END),0) uncosted_count,
                   COALESCE(SUM(CASE WHEN item_count=0 OR uncosted_lines>0 THEN total_cents ELSE 0 END),0) uncosted_revenue_cents
            FROM sale_costs
            """;
        long salesRevenue,salesCogs,costedSalesRevenue,salesUncostedRevenue,salesUncosted;
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(salesSql)){
            p.setString(1,from.toString());p.setString(2,to.toString());
            try(ResultSet r=p.executeQuery()){r.next();salesRevenue=r.getLong("revenue_cents");salesCogs=r.getLong("costed_cogs_cents");costedSalesRevenue=r.getLong("costed_revenue_cents");salesUncosted=r.getLong("uncosted_count");salesUncostedRevenue=r.getLong("uncosted_revenue_cents");}
        }
        String dispensingSql="""
            SELECT COALESCE(SUM(total_cents),0) revenue_cents,
                   COALESCE(SUM(CASE WHEN unit_cost_cents IS NOT NULL THEN quantity*unit_cost_cents ELSE 0 END),0) costed_cogs_cents,
                   COALESCE(SUM(CASE WHEN unit_cost_cents IS NOT NULL THEN total_cents ELSE 0 END),0) costed_revenue_cents,
                   COALESCE(SUM(CASE WHEN unit_cost_cents IS NULL THEN 1 ELSE 0 END),0) uncosted_count,
                   COALESCE(SUM(CASE WHEN unit_cost_cents IS NULL THEN total_cents ELSE 0 END),0) uncosted_revenue_cents
            FROM dispensing WHERE date(dispensed_at) BETWEEN date(?) AND date(?)
            """;
        long dispensingRevenue,dispensingCogs,costedDispensingRevenue,dispensingUncostedRevenue,dispensingUncosted;
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(dispensingSql)){
            p.setString(1,from.toString());p.setString(2,to.toString());
            try(ResultSet r=p.executeQuery()){r.next();dispensingRevenue=r.getLong("revenue_cents");dispensingCogs=r.getLong("costed_cogs_cents");costedDispensingRevenue=r.getLong("costed_revenue_cents");dispensingUncosted=r.getLong("uncosted_count");dispensingUncostedRevenue=r.getLong("uncosted_revenue_cents");}
        }
        return new ProfitSummary(medipharm.util.Money.fromMinorUnits(salesRevenue),
                medipharm.util.Money.fromMinorUnits(salesCogs),
                medipharm.util.Money.fromMinorUnits(costedSalesRevenue-salesCogs),salesUncosted,
                medipharm.util.Money.fromMinorUnits(salesUncostedRevenue),
                medipharm.util.Money.fromMinorUnits(dispensingRevenue),
                medipharm.util.Money.fromMinorUnits(dispensingCogs),
                medipharm.util.Money.fromMinorUnits(costedDispensingRevenue-dispensingCogs),dispensingUncosted,
                medipharm.util.Money.fromMinorUnits(dispensingUncostedRevenue));
    }

    public static double salesTotal(LocalDate from,LocalDate to)throws SQLException{try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT COALESCE(SUM(total_cents),0) FROM sales WHERE status='COMPLETED' AND date(created_at) BETWEEN date(?) AND date(?)")){p.setString(1,from.toString());p.setString(2,to.toString());try(ResultSet r=p.executeQuery()){return r.next()?medipharm.util.Money.fromMinorUnits(r.getLong(1)):0;}}}
    public static long salesCount(LocalDate from,LocalDate to)throws SQLException{try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement("SELECT COUNT(*) FROM sales WHERE status='COMPLETED' AND date(created_at) BETWEEN date(?) AND date(?)")){p.setString(1,from.toString());p.setString(2,to.toString());try(ResultSet r=p.executeQuery()){return r.next()?r.getLong(1):0;}}}
    private static void audit(Connection c,String user,String action,String details)throws SQLException{try(PreparedStatement p=c.prepareStatement("INSERT INTO audit_log(username,action,details) VALUES(?,?,?)")){p.setString(1,user);p.setString(2,action);p.setString(3,details);p.executeUpdate();}}
    private static double round(double n){return Math.round(n*100.0)/100.0;}
}

# Medipharm

Desktop pharmacy management system built with Java 21, JavaFX 21.0.2, Maven and SQLite.

## Modules
- Secure login and password management with PBKDF2 password hashes.
- Role-based user administration (ADMIN, PHARMACIST and CASHIER).
- Medicine and batch inventory with barcode, category, expiry, stock and selling/cost prices.
- Retail Point of Sale with multi-item cart, discounts, payment methods, cash change, transaction records and printable receipts.
- Administrator-authorized full-sale refunds with stock restoration and audit history.
- Patient registration and prescription dispensing, maintained separately from retail POS sales.
- Supplier registration and purchase receiving, updating on-hand stock.
- Dashboard KPIs and sales, purchases, dispensing and stock-cost reports.

## Data safety
The runtime database remains at `~/.medipharm/Medipharm.db`. Startup performs additive `CREATE TABLE IF NOT EXISTS` and `ALTER TABLE ADD COLUMN` migrations. Existing medicines, patients, dispensing records, suppliers, purchases and users are retained. Back up the database before deploying application updates. Sales checkout, dispensing, receiving and refunds use database transactions.

## Build and run
```text
mvn clean package
mvn javafx:run
```

## Operational notes
- Each medicine row represents a stock batch. Use a separate row for each batch/expiry.
- Expired batches are blocked at POS checkout.
- Refunds are full-sale refunds and require an ADMIN session; stock is restored in the same database transaction.
- Profit is not reported because reliable historical unit-cost snapshots are not yet maintained for every legacy purchase/sale. The stock-cost figure is an estimate based on the latest recorded cost per medicine row.
- Configure your payment processor separately before treating card or mobile-money selections as externally verified payments. This version records the selected tender type and amount entered by the cashier.

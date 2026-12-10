package medipharm.services;

import medipharm.config.Database;
import java.sql.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/** Reporting read model. Keeps report SQL and database access out of JavaFX. */
public final class ReportsService {
    private ReportsService() {}

    public record Summary(List<SalesService.SaleRecord> sales, double revenue, long saleCount,
                          double purchaseValue, double dispensingRevenue, long dispensingCount,
                          double stockValue, long unknownStockUnits,
                          SalesService.ProfitSummary profit) {}

    public static Summary load(LocalDate from, LocalDate to) throws SQLException {
        if (from == null || to == null || to.isBefore(from))
            throw new IllegalArgumentException("A valid report date range is required.");
        List<SalesService.SaleRecord> sales=SalesService.salesBetween(from,to);
        double revenue=SalesService.salesTotal(from,to);
        long saleCount=SalesService.salesCount(from,to);
        double purchases,dispensing,stock;
        long dispenseCount,unknownStock;
        try(Connection c=Database.getConnection()) {
            purchases=money(c,"SELECT COALESCE(SUM(quantity*unit_cost_cents)/100.0,0) FROM purchases WHERE date(purchased_at,'localtime') BETWEEN date(?) AND date(?)",from,to);
            dispensing=money(c,"SELECT COALESCE(SUM(total_cents)/100.0,0) FROM dispensing WHERE date(dispensed_at,'localtime') BETWEEN date(?) AND date(?)",from,to);
            dispenseCount=count(c,"SELECT COUNT(*) FROM dispensing WHERE date(dispensed_at,'localtime') BETWEEN date(?) AND date(?)",from,to);
            stock=money(c,"SELECT COALESCE(SUM(stock*cost_price_cents)/100.0,0) FROM medicines WHERE deleted_at IS NULL AND cost_price_cents>0",null,null);
            unknownStock=count(c,"SELECT COALESCE(SUM(stock),0) FROM medicines WHERE deleted_at IS NULL AND stock>0 AND cost_price_cents<=0",null,null);
        }
        return new Summary(sales,revenue,saleCount,purchases,dispensing,dispenseCount,stock,unknownStock,
                SalesService.profitSummary(from,to));
    }

    private static long count(Connection c,String sql,LocalDate from,LocalDate to)throws SQLException {
        try(PreparedStatement p=c.prepareStatement(sql)) {
            if(from!=null){p.setString(1,from.toString());p.setString(2,to.toString());}
            try(ResultSet r=p.executeQuery()){return r.next()?r.getLong(1):0L;}
        }
    }

    private static double money(Connection c,String sql,LocalDate from,LocalDate to)throws SQLException {
        try(PreparedStatement p=c.prepareStatement(sql)) {
            if(from!=null){p.setString(1,from.toString());p.setString(2,to.toString());}
            try(ResultSet r=p.executeQuery()){return r.next()?r.getDouble(1):0.0;}
        }
    }
}

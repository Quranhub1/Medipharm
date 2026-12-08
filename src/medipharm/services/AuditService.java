package medipharm.services;

import medipharm.config.Database;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

/** Read-only audit trail access for authorized administrators. */
public final class AuditService {
    private AuditService() {}

    public record AuditEvent(long id,String timestamp,String username,String action,String details) {}

    public static List<AuditEvent> recent(int requestedLimit) throws SQLException {
        int limit=Math.max(1,Math.min(requestedLimit,1000));
        List<AuditEvent> events=new ArrayList<>();
        String sql="SELECT id,datetime(created_at,'localtime'),COALESCE(username,''),action,COALESCE(details,'') FROM audit_log ORDER BY id DESC LIMIT ?";
        try(Connection c=Database.getConnection();PreparedStatement p=c.prepareStatement(sql)){
            p.setInt(1,limit);
            try(ResultSet r=p.executeQuery()){
                while(r.next())events.add(new AuditEvent(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5)));
            }
        }
        return events;
    }

    public static long count() throws SQLException {
        try(Connection c=Database.getConnection();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT COUNT(*) FROM audit_log")){
            return r.next()?r.getLong(1):0L;
        }
    }
}

import java.sql.*;
import java.util.*;

// One-time, local V1 H2 to an empty MySQL workspace. Never overwrites existing claims.
class ImportDemo {
    public static void main(String[] args) throws Exception {
        try(Connection source=DriverManager.getConnection("jdbc:h2:file:./data/private/workbench;MODE=MySQL;DATABASE_TO_LOWER=TRUE;ACCESS_MODE_DATA=r;IFEXISTS=TRUE","sa","");
            Connection dest=DriverManager.getConnection("jdbc:mysql://127.0.0.1:13317/claimguard_workspace?connectionTimeZone=LOCAL","cgapp",System.getenv("CG_IMPORT_PASSWORD"))){
            dest.setAutoCommit(false);
            try{
                for(String table: List.of("cg_claim","cg_claim_item","cg_review_task","cg_audit_event")){
                    try(var check=dest.createStatement();var rs=check.executeQuery("SELECT COUNT(*) FROM "+table)){
                        rs.next();
                        if(rs.getInt(1)!=0)throw new IllegalStateException("Destination must be empty: "+table);
                    }
                    try(var query=source.createStatement();var rs=query.executeQuery("SELECT * FROM "+table+" ORDER BY id")){
                        int count=rs.getMetaData().getColumnCount();
                        List<String> columns=new ArrayList<>();
                        for(int i=1;i<=count;i++)columns.add(rs.getMetaData().getColumnName(i));
                        String sql="INSERT INTO "+table+" ("+String.join(",",columns)+") VALUES ("+String.join(",",Collections.nCopies(count,"?"))+")";
                        try(var write=dest.prepareStatement(sql)){
                            int rows=0;
                            while(rs.next()){
                                for(int i=1;i<=count;i++)write.setObject(i,rs.getObject(i));
                                write.executeUpdate();
                                rows++;
                            }
                            System.out.println(table+" "+rows);
                        }
                    }
                }
                try(var s=dest.createStatement()){
                    s.executeUpdate("UPDATE cg_claim c SET approval_role=IF((SELECT SUM(amount) FROM cg_claim_item i WHERE i.claim_id=c.claim_id)>3000,'MANAGER','FINANCE') WHERE status='pending_human_review'");
                }
                dest.commit();
            }catch(Exception e){dest.rollback();throw e;}
        }
    }
}

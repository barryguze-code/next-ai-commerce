package com.nextaicommerce.platform.collaboration;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
/** Reasons describe a closed task; they never extend its lifecycle states. */
public final class CollaborationCloseReason {
 private CollaborationCloseReason(){}
 public static final List<String> GENERAL=List.of("COMPLETED","UNRESOLVED");
 public static final List<String> SKU=List.of("COMPLETED","UNRESOLVED","AMAZON_APPROVAL","INVOICE_NEEDED");
 public static String normalize(String value,boolean sku){String reason=value==null||value.isBlank()?"COMPLETED":value;if(!(sku?SKU:GENERAL).contains(reason))throw new IllegalArgumentException("Choose an available close reason.");return reason;}
 public static String label(String reason){return switch(reason){case "COMPLETED"->"Completed";case "UNRESOLVED"->"Unresolved";case "AMAZON_APPROVAL"->"Amazon Approval";case "INVOICE_NEEDED"->"Invoice Needed";default->"Closed";};}
 static boolean sku(JdbcTemplate jdbc,UUID tenant,UUID review){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sku_hunter_template_files f WHERE f.tenant_id=? AND f.review_id=?) OR EXISTS(SELECT 1 FROM sku_hunter_batches b WHERE b.tenant_id=? AND b.review_id=?)",Boolean.class,tenant,review,tenant,review));}
}

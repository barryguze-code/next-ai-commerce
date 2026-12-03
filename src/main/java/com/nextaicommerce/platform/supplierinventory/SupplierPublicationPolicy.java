package com.nextaicommerce.platform.supplierinventory;
import org.springframework.stereotype.Component;import org.springframework.beans.factory.annotation.Value;
/** Supplier quantity transport only. Ordinary Amazon writes remain independently disabled. */
@Component
public final class SupplierPublicationPolicy{
 private final boolean live;private final java.time.Instant activatedAt;
 public SupplierPublicationPolicy(@Value("${app.amazon.supplier-inventory-publication-enabled:false}")boolean enabled,@Value("${app.amazon.supplier-inventory-publication-mode:DRY_RUN}")String mode,@Value("${app.local-development:false}")boolean local,@Value("${app.local.manual-sync-only:false}")boolean localManual,@Value("${app.amazon.supplier-inventory-publication-activated-at:}")String activated){if(!mode.equals("LIVE")&&!mode.equals("DRY_RUN"))throw new IllegalArgumentException("Unknown supplier publication mode");if(enabled&&mode.equals("LIVE")&&(local||localManual))throw new IllegalStateException("Supplier live publication is forbidden in Local UAT");live=enabled&&mode.equals("LIVE")&&!local&&!localManual;activatedAt=activated==null||activated.isBlank()?null:java.time.Instant.parse(activated);if(live&&(activatedAt==null||activatedAt.isAfter(java.time.Instant.now())))throw new IllegalStateException("Supplier live publication requires an explicit activation instant");}
 public boolean live(){return live;}public boolean newEvent(java.time.Instant at){return live&&at!=null&&!at.isBefore(activatedAt);}public String mode(){return live?"LIVE":"DRY_RUN";}
}

package com.nextaicommerce.platform.shipping;
import java.util.*;import java.math.BigDecimal;
/** Saved geometry is immutable; packed weight remains per-shipment input. No carrier calls or profile writes. */
final class BuyShippingPackages {
 private BuyShippingPackages(){}
 static BuyShippingService.PackageInput resolve(BuyShippingService.PackageInput box,List<BuyShippingRepository.PackageProfile> profiles){
  if(box==null)throw new IllegalArgumentException("Choose a package.");
  if(box.profileId()!=null){var saved=profiles.stream().filter(p->p.id().equals(box.profileId())).findFirst().orElseThrow(()->new IllegalArgumentException("Saved package was not found in this Amazon store."));
   if(!same(box.length(),saved.length())||!same(box.width(),saved.width())||!same(box.height(),saved.height())||!Objects.equals(box.dimensionUnit(),saved.dimensionUnit())||!text(box.name()).equals(text(saved.name()))||!text(box.containerCode()).equals(text(saved.containerCode()))||!text(box.preferredCarrier()).equals(text(saved.preferredCarrier()))||!text(box.temperatureClass()).equals(text(saved.temperatureClass())))throw new IllegalArgumentException("Saved package details are read-only. Choose a new package to change them.");
  }
  if(box.containerCode()!=null&&box.containerCode().startsWith("FEDEX:")){
   var preset=FedExPackaging.option(box.containerCode().substring(6));
   if(preset.length()==null||!"inches".equals(box.dimensionUnit())||!same(box.length(),preset.length())||!same(box.width(),preset.width())||!same(box.height(),preset.height()))throw new IllegalArgumentException("FedEx package dimensions are fixed. Select the package again.");
  }
  return box;
 }
 static boolean same(BigDecimal a,BigDecimal b){return a!=null&&b!=null&&a.compareTo(b)==0;}
 static String text(String value){return value==null?"":value;}
 static boolean sameStoredDetails(BuyShippingRepository.PackageProfile a,BuyShippingRepository.PackageProfile b){return text(a.name()).equals(text(b.name()))&&text(a.containerCode()).equals(text(b.containerCode()))&&same(a.length(),b.length())&&same(a.width(),b.width())&&same(a.height(),b.height())&&text(a.dimensionUnit()).equals(text(b.dimensionUnit()))&&text(a.preferredCarrier()).equals(text(b.preferredCarrier()))&&text(a.temperatureClass()).equals(text(b.temperatureClass()));}
}

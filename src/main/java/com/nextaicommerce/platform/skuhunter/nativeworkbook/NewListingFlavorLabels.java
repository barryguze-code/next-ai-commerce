package com.nextaicommerce.platform.skuhunter.nativeworkbook;
import java.util.*;
/** Template-only disambiguation; catalogue flavor and existing seller identity are unchanged. */
public final class NewListingFlavorLabels {
 public record Product(String id,String flavor,String verifiedRetailSize){}
 public static Map<String,String> labels(List<Product> products){var byFlavor=new LinkedHashMap<String,List<Product>>();var ids=new HashSet<String>();for(var p:products){if(p.id()==null||p.id().isBlank()||!ids.add(p.id())||p.flavor()==null||p.flavor().isBlank())throw new IllegalArgumentException("One sourced flavor per distinct retail product is required.");byFlavor.computeIfAbsent(p.flavor().strip().toLowerCase(Locale.ROOT),k->new ArrayList<>()).add(p);}var result=new LinkedHashMap<String,String>();for(var family:byFlavor.values()){boolean multipleSizes=family.stream().map(Product::verifiedRetailSize).filter(Objects::nonNull).map(String::strip).filter(s->!s.isBlank()).distinct().count()>1;for(var p:family){if(multipleSizes&&(p.verifiedRetailSize()==null||p.verifiedRetailSize().isBlank()))throw new IllegalArgumentException("Confirm retail size before qualifying duplicate flavor.");result.put(p.id(),p.flavor().strip()+(multipleSizes?" — "+p.verifiedRetailSize().strip():""));}}return Map.copyOf(result);}
 private NewListingFlavorLabels(){}
}

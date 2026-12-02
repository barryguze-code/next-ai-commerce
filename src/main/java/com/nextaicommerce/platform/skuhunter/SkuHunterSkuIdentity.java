package com.nextaicommerce.platform.skuhunter;
import java.util.*;import java.util.regex.Pattern;
/** Owner-approved equivalence is limited to the terminal numeric pack marker xEA / XEA. */
final class SkuHunterSkuIdentity {
 private static final Pattern PACK=Pattern.compile("^(.*[0-9])([xX])EA$");
 static Set<String> variants(String sku){if(sku==null)return Set.of();var match=PACK.matcher(sku);if(!match.matches())return Set.of(sku);var result=new LinkedHashSet<String>();result.add(sku);result.add(match.group(1)+(match.group(2).equals("x")?"X":"x")+"EA");return Collections.unmodifiableSet(result);}
 static String resolve(String requested,Collection<String> observed){if(observed.contains(requested))return requested;var candidates=variants(requested).stream().filter(observed::contains).toList();return candidates.size()==1?candidates.getFirst():null;}
}

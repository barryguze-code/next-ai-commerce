package com.nextaicommerce.platform.skuhunter;
import java.math.*;import java.util.*;
/** Forward FBA estimate from a complete exact-price Amazon fee basis; never an FBM parcel forecast. */
public final class SkuHunterFbaEstimate {
 private SkuHunterFbaEstimate(){}
 public record Result(BigDecimal price,BigDecimal productCost,BigDecimal fulfillmentFee,BigDecimal referralFee,BigDecimal inbound,BigDecimal profit,List<String> missing,BigDecimal totalFees,BigDecimal otherFees,String priceBasis,String priceWarning){}
 /** Legacy component-only inputs are incomplete; unrecorded fees are never assumed zero. */
 public static Result calculate(BigDecimal cost,BigDecimal price,BigDecimal fba,BigDecimal referral,BigDecimal inbound){return calculate(cost,price,fba,referral,inbound,null,"UNSPECIFIED","");}
 public static Result calculate(BigDecimal productCost,BigDecimal price,BigDecimal fulfillment,BigDecimal referral,BigDecimal inbound,BigDecimal total,String basis,String warning){
  var missing=new ArrayList<String>();check(productCost,"Product cost",missing);check(price,"Exact-price Amazon fee estimate",missing);check(fulfillment,"Amazon FBA fulfillment fee",missing);check(referral,"Amazon referral fee",missing);check(inbound,"Inbound shipping and placement",missing);check(total,"Complete Amazon fee total",missing);
  if(!Set.of("OBSERVED_REFERENCE","APPROVED_PLANNING").contains(Objects.toString(basis,"")))missing.add("Verified fee price basis");
  BigDecimal other=total==null||fulfillment==null||referral==null?null:total.subtract(fulfillment).subtract(referral);if(other!=null&&other.signum()<0)missing.add("Consistent Amazon fee total");
  BigDecimal profit=missing.isEmpty()?price.subtract(productCost).subtract(total).subtract(inbound).setScale(2,RoundingMode.HALF_UP):null;
  return new Result(price,productCost,fulfillment,referral,inbound,profit,List.copyOf(missing),total,other,basis,Objects.toString(warning,""));
 }
 private static void check(BigDecimal n,String label,List<String> missing){if(n==null||n.signum()<0)missing.add(label);}
}

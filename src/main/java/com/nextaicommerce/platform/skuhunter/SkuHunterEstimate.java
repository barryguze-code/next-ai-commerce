package com.nextaicommerce.platform.skuhunter;
import java.math.*;import java.util.*;
import com.nextaicommerce.platform.profit.ProfitEstimate;
/** Prospective FBM planning only. Unknown inputs are never zero; no marketplace operations. */
public final class SkuHunterEstimate {
 private SkuHunterEstimate(){}
 public record Inputs(BigDecimal unitCost,Integer pack,BigDecimal shipping,BigDecimal extras,BigDecimal markup,
                      String feePolicy,BigDecimal exactRate,boolean weightKnown,boolean fitVerified,boolean cold,boolean coldValidated){}
 public record Result(BigDecimal productCost,BigDecimal shipping,BigDecimal extras,BigDecimal landed,
                      BigDecimal targetProfit,BigDecimal price,BigDecimal referralFee,BigDecimal profit,List<String> missing){
  public boolean complete(){return price!=null&&profit!=null;}
 }
 public static Result calculate(Inputs i){return calculate(i,true);}
 /** Monetary scenario only; does not certify weight, fit, cold chain or listing eligibility. */
 public static Result planningScenario(Inputs i){return calculate(i,false);}
 /** Forward profit at the producer's stated price, never substitutes a new target price. */
 public static Result forecastAtPrice(Inputs i,BigDecimal producerPrice){
  var basis=planningScenario(i);if(!basis.complete())return basis;
  if(producerPrice==null||producerPrice.signum()<=0)throw new IllegalArgumentException("A positive producer forecast price is required");
  BigDecimal price=money(producerPrice),fee=money(price.multiply(rate(i,price)));
  return new Result(basis.productCost(),basis.shipping(),basis.extras(),basis.landed(),basis.targetProfit(),price,fee,money(price.subtract(fee).subtract(basis.landed())),List.of());
 }
 private static Result calculate(Inputs i,boolean requirePhysical){
  var missing=new ArrayList<String>();
  check(i.unitCost(),"Confirmed product cost",missing);check(i.shipping(),"Package / shipping estimate",missing);check(i.extras(),"Packaging / coolant extras",missing);check(i.markup(),"Approved markup target",missing);
  if(i.pack()==null||i.pack()<1)missing.add("Pack quantity");
  if(requirePhysical&&!i.weightKnown())missing.add("Measured packed weight");if(requirePhysical&&!i.fitVerified())missing.add("Verified package fit");
  if(requirePhysical&&i.cold()&&!i.coldValidated())missing.add("Validated cold-chain packout");
  if(!Set.of("PLATFORM_GROCERY","EXACT_RATE").contains(Objects.toString(i.feePolicy(),"")))missing.add("Referral fee basis");
  if("EXACT_RATE".equals(i.feePolicy())&&(i.exactRate()==null||i.exactRate().signum()<0||i.exactRate().compareTo(BigDecimal.ONE)>=0))missing.add("Valid exact referral rate");
  BigDecimal product=i.unitCost()!=null&&i.unitCost().signum()>=0&&i.pack()!=null&&i.pack()>0?money(i.unitCost().multiply(BigDecimal.valueOf(i.pack()))):null;
  if(!missing.isEmpty())return new Result(product,i.shipping(),i.extras(),null,null,null,null,null,List.copyOf(missing));
  BigDecimal landed=money(product.add(i.shipping()).add(i.extras())),target=landed.multiply(i.markup()).setScale(2,RoundingMode.CEILING);
  BigDecimal numerator=landed.add(target),price;
  if("PLATFORM_GROCERY".equals(i.feePolicy())){
   price=ceil(numerator,new BigDecimal("0.08"));if(price.compareTo(new BigDecimal("15.00"))>0)price=ceil(numerator,new BigDecimal("0.15"));
  }else price=ceil(numerator,i.exactRate());
  BigDecimal fee=money(price.multiply(rate(i,price))),profit=money(price.subtract(fee).subtract(landed));
  // Fee rounding must not leave the displayed net below the approved dollar target.
  for(int n=0;profit.compareTo(target)<0&&n<3;n++){
   price=price.add(new BigDecimal("0.01"));if("PLATFORM_GROCERY".equals(i.feePolicy())&&price.compareTo(new BigDecimal("15.00"))>0)price=price.max(ceil(numerator,new BigDecimal("0.15")));
   fee=money(price.multiply(rate(i,price)));profit=money(price.subtract(fee).subtract(landed));
  }
  if(profit.compareTo(target)<0)throw new IllegalArgumentException("Unable to meet the approved target with cent rounding");
  return new Result(product,money(i.shipping()),money(i.extras()),landed,target,price,fee,profit,List.of());
 }
 private static void check(BigDecimal v,String label,List<String> missing){if(v==null||v.signum()<0)missing.add(label);}
 private static BigDecimal rate(Inputs i,BigDecimal price){return "PLATFORM_GROCERY".equals(i.feePolicy())?ProfitEstimate.referralRate(price):i.exactRate();}
 private static BigDecimal ceil(BigDecimal n,BigDecimal rate){return n.divide(BigDecimal.ONE.subtract(rate),2,RoundingMode.CEILING);}
 private static BigDecimal money(BigDecimal v){return v.setScale(2,RoundingMode.HALF_UP);}
}

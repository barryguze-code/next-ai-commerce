package com.nextaicommerce.platform.skuhunter.nativeworkbook;

import java.util.*;

/** Owner-approved whole-each planning ladder. Call only with a confirmed case count. */
public final class NewListingPackSelection {
 private NewListingPackSelection() {}
 public static List<Integer> packs(int caseEaches) {
  if(caseEaches<1)throw new IllegalArgumentException("Confirm a positive whole case count in retail eaches.");
  if(caseEaches==1)return List.of(1);
  var result=new TreeSet<Integer>();
  if(caseEaches<=12){for(int n:new int[]{2,4,6,caseEaches})if(n<=caseEaches)result.add(n);}
  else if(caseEaches%4==0){for(int quarter=1;quarter<=4;quarter++)result.add(caseEaches/4*quarter);}
  else {
   for(int quarter=1;quarter<=3;quarter++){
    long target=(long)caseEaches*quarter; // quarter-eaches; avoid floating rounding and integer overflow
    long floor=target/24*6;
    var choices=new TreeSet<Long>(List.of(3L,6L,floor,floor+6,((long)caseEaches-1)/6*6));
    long selected=choices.stream().filter(n->n>=3&&n<caseEaches&&(n==3||n%6==0)).min(Comparator.<Long>comparingLong(n->Math.abs(4*n-target)).thenComparingLong(n->n)).orElseThrow();
    result.add(Math.toIntExact(selected));
   }
   result.add(caseEaches);
  }
  return List.copyOf(result);
 }
}

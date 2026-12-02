package com.nextaicommerce.platform.skuhunter.nativeworkbook;
import java.math.BigDecimal;import java.util.*;import java.util.regex.*;
/** Deliberately small, inert interpreter for native requirement expressions. Unknown never means pass. */
final class NativeCondition {
 enum Truth{TRUE,FALSE,UNKNOWN}
 private static final Object UNKNOWN=new Object();
 static Truth evaluate(String formula,Map<String,String> row){return evaluate(formula,row,Map.of());}
 static Truth evaluate(String formula,Map<String,String> row,Map<String,List<String>> lists){if(formula==null||formula.isBlank())return Truth.UNKNOWN;try{var p=new Parser(formula.startsWith("=")?formula.substring(1):formula,row,lists);Object value=p.expression();if(p.at!=p.input.length())return Truth.UNKNOWN;return truth(value);}catch(RuntimeException ex){return Truth.UNKNOWN;}}
 static Truth truth(Object v){if(v==UNKNOWN)return Truth.UNKNOWN;if(v instanceof Boolean b)return b?Truth.TRUE:Truth.FALSE;if(v instanceof BigDecimal b)return b.signum()==0?Truth.FALSE:Truth.TRUE;if(v instanceof String s&&s.equalsIgnoreCase("TRUE"))return Truth.TRUE;if(v instanceof String s&&s.equalsIgnoreCase("FALSE"))return Truth.FALSE;return Truth.UNKNOWN;}
 private static final class Parser{
  final String input;final Map<String,String> row;final Map<String,List<String>> lists;int at;
  Parser(String text,Map<String,String> row,Map<String,List<String>> lists){this.lists=lists;if(text.length()>32000)throw new IllegalArgumentException();this.input=text;this.row=row;}
  void space(){while(at<input.length()&&Character.isWhitespace(input.charAt(at)))at++;}
  boolean eat(String t){space();if(input.startsWith(t,at)){at+=t.length();return true;}return false;}
  Object expression(){Object left=value();space();for(String op:List.of("<>",">=","<=","=",">","<"))if(eat(op)){Object right=value();if(left==UNKNOWN||right==UNKNOWN)return UNKNOWN;int cmp;if(left instanceof BigDecimal a&&right instanceof BigDecimal b)cmp=a.compareTo(b);else cmp=left.toString().compareToIgnoreCase(right.toString());return switch(op){case "<>"->cmp!=0;case ">="->cmp>=0;case "<="->cmp<=0;case "="->cmp==0;case ">"->cmp>0;default->cmp<0;};}return left;}
  Object value(){space();if(eat("(")){Object v=expression();if(!eat(")"))throw new IllegalArgumentException();return v;}if(eat("\"")){StringBuilder out=new StringBuilder();while(at<input.length()){char c=input.charAt(at++);if(c=='"'){if(at<input.length()&&input.charAt(at)=='"'){at++;out.append('"');}else return out.toString();}else out.append(c);}throw new IllegalArgumentException();}
   var cell=Pattern.compile("(?:Template!)?\\$?([A-Z]+)(\\$?)([0-9]+)").matcher(input.substring(at));if(cell.lookingAt()){at+=cell.end();if(!cell.group(2).isEmpty())return UNKNOWN;return row.getOrDefault(cell.group(1),"");}
   var number=Pattern.compile("-?[0-9]+(?:\\.[0-9]+)?").matcher(input.substring(at));if(number.lookingAt()){at+=number.end();return new BigDecimal(number.group());}
   var name=Pattern.compile("[A-Za-z_][A-Za-z0-9_.]*").matcher(input.substring(at));if(!name.lookingAt())throw new IllegalArgumentException();String n=name.group().toUpperCase(Locale.ROOT);at+=name.end();if(!eat("("))return n.equals("TRUE")?true:n.equals("FALSE")?false:lists.getOrDefault(n,null)==null?UNKNOWN:lists.get(n);var args=new ArrayList<Object>();if(!eat(")")){do{args.add(expression());}while(eat(","));if(!eat(")"))throw new IllegalArgumentException();}return function(n,args);
  }
  Object function(String n,List<Object>a){
   if(n.equals("AND")||n.equals("OR")){boolean and=n.equals("AND"),unknown=false;for(Object v:a){Truth t=truth(v);if(t==Truth.UNKNOWN)unknown=true;else if(and&&t==Truth.FALSE)return false;else if(!and&&t==Truth.TRUE)return true;}return unknown?UNKNOWN:and;}
   if(n.equals("NOT")&&a.size()==1){Truth t=truth(a.getFirst());return t==Truth.UNKNOWN?UNKNOWN:t==Truth.FALSE;}
   if(n.equals("IF")&&a.size()==3){Truth t=truth(a.getFirst());return t==Truth.UNKNOWN?UNKNOWN:a.get(t==Truth.TRUE?1:2);}
   if(n.equals("COUNTIF")&&a.size()==2&&a.get(0) instanceof List<?> list&&a.get(1)!=UNKNOWN){String criterion=a.get(1).toString();if(criterion.contains("*")||criterion.contains("?"))return UNKNOWN;return BigDecimal.valueOf(list.stream().filter(v->Objects.toString(v,"").equalsIgnoreCase(criterion)).count());}
   if(a.stream().anyMatch(v->v==UNKNOWN))return UNKNOWN;
   return switch(n){case "LEN"->a.size()==1?BigDecimal.valueOf(a.getFirst().toString().length()):UNKNOWN;case "ISBLANK"->a.size()==1?a.getFirst().toString().isEmpty():UNKNOWN;case "ISNUMBER"->a.size()==1?a.getFirst() instanceof BigDecimal:UNKNOWN;case "VALUE"->a.size()==1?new BigDecimal(a.getFirst().toString()):UNKNOWN;case "EXACT"->a.size()==2?a.get(0).equals(a.get(1)):UNKNOWN;case "UPPER"->a.size()==1?a.getFirst().toString().toUpperCase(Locale.ROOT):UNKNOWN;case "LOWER"->a.size()==1?a.getFirst().toString().toLowerCase(Locale.ROOT):UNKNOWN;case "TRUE"->a.isEmpty()?true:UNKNOWN;case "FALSE"->a.isEmpty()?false:UNKNOWN;default->UNKNOWN;};
  }
 }
}

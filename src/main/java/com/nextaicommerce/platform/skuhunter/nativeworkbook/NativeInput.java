package com.nextaicommerce.platform.skuhunter.nativeworkbook;
import java.util.*;
/** Fact values are strings so identifiers retain leading zeros; source/basis remain independently inspectable. */
public record NativeInput(String sku,String role,Map<String,Fact> facts,List<String> blockers,IdentifierEvidence identifierEvidence){
 public NativeInput(String sku,String role,Map<String,Fact> facts,List<String> blockers){this(sku,role,facts,blockers,null);}
 /** Owner-selected draft output policy; barcode evidence remains separate and is not erased or treated as exemption approval. */
 public NativeInput requestGtinExempt(String ownerSource){
  if(role.equals("PARENT"))return this;
  if(ownerSource==null||ownerSource.isBlank())throw new IllegalArgumentException("Owner instruction source is required.");
  var selected=new LinkedHashMap<>(facts);selected.remove("pack.identifier");
  selected.put("pack.identifierType",new Fact("GTIN Exempt",ownerSource,"","OWNER_REQUESTED_DRAFT_POLICY_NOT_AMAZON_APPROVAL",false));
  return new NativeInput(sku,role,selected,blockers,identifierEvidence);
 }
 /** Explicit owner choice for a draft, independently checked against saved account template names. */
 public NativeInput requestShippingTemplate(String name,String ownerSource){
  if(role.equals("PARENT"))return this;
  if(name==null||name.isBlank()||name.length()>200||ownerSource==null||ownerSource.isBlank())throw new IllegalArgumentException("Shipping template name and owner source are required.");
  var selected=new LinkedHashMap<>(facts);selected.put("offer.shippingTemplate",new Fact(name,ownerSource,"","OWNER_REQUESTED_SHIPPING_TEMPLATE",false));
  return new NativeInput(sku,role,selected,blockers,identifierEvidence);
 }
 public record IdentifierEvidence(String item,String retailUpc,int packUnits,String identifier,String sourceReference,String sourceSha256,boolean configurationVerified){}
 public NativeInput{if(sku==null||sku.isBlank()||sku.length()>40||!Set.of("PARENT","CHILD").contains(role))throw new IllegalArgumentException("Invalid native row identity.");facts=Map.copyOf(facts);blockers=List.copyOf(blockers);}
 public record Fact(String value,String source,String unit,String basis,boolean conflict){
  public Fact{if(value!=null&&!value.isBlank()&&(source==null||source.isBlank()||basis==null||basis.isBlank()))throw new IllegalArgumentException("A populated fact needs source and basis.");}
 }
}

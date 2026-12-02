package com.nextaicommerce.platform.skuhunter.nativeworkbook;
import java.util.*;
/** Complete, pinned per-column contract. Physical addresses locate cells, never identify business fields. */
public record NativeTemplateContract(String marketplace,String language,String productType,String schema,String version,int labelRow,int attributeRow,int dataRow,List<Column> columns,Map<String,List<String>> conditionLists){
 public record Column(String key,String label,String address,String description,String requirement,String requiredFormula,String inapplicableFormula,List<String> allowedValues,Map<String,String> aliases,NativeWorkbook.Validation validation,NativeBindings.Binding binding){}
 public static NativeTemplateContract inspect(NativeWorkbook workbook,String type,String expectedMarket,String expectedLanguage,String expectedSchema){
  String market=workbook.settings().get("primaryMarketplaceId"),language=workbook.settings().get("contentLanguageTag");
  // Current native metadata may carry Amazon's namespaced marketplace identifier.
  if(market==null||!market.equals("amzn1.mp.o."+expectedMarket)||!Objects.equals(language,expectedLanguage))throw new IllegalArgumentException("Template marketplace/language differs from the selected account.");
  String signature=workbook.settings().get("TemplateSignature");if(signature==null||!new String(Base64.getDecoder().decode(signature),java.nio.charset.StandardCharsets.UTF_8).equals(type))throw new IllegalArgumentException("Template product type differs from its native signature.");
  String nativeSchema=workbook.settings().get("productTypeRequirement");if(!Objects.equals(nativeSchema,expectedSchema)||!Objects.equals(workbook.settings().get("listingsItemRequirement"),expectedSchema)||!"unified".equals(workbook.settings().get("TemplateType")))throw new IllegalArgumentException("Native schema contract differs from selected registry key.");
  String nativeVersion=workbook.settings().get("Version"),identifier=workbook.settings().get("templateIdentifier");if(nativeVersion==null||!nativeVersion.matches("20[0-9]{2}\\.[0-9]{4}")||identifier==null)throw new IllegalArgumentException("Native version is missing.");try{UUID.fromString(identifier);}catch(IllegalArgumentException e){throw new IllegalArgumentException("Native template identifier is invalid.");}
  if(workbook.labelRow()<1||workbook.attributeRow()<=workbook.labelRow()||workbook.dataRow()<=workbook.attributeRow()||workbook.headers().isEmpty())throw new IllegalArgumentException("Native header/data row contract is invalid.");
  var definitions=workbook.definitions();var keys=new HashSet<String>();var columns=new ArrayList<Column>();
  for(var entry:workbook.headers().entrySet()){String key=entry.getValue();if(key==null||key.isBlank()||!keys.add(key))throw new IllegalArgumentException("Duplicate or empty canonical native header.");var d=definitions.get(key);if(d==null){var repeated=definitions.get(key.replaceAll("#\\d+","#1"));if(repeated!=null)d=new NativeWorkbook.Definition(repeated.explanation(),"Repeated slot; native per-column required condition applies");}if(d==null)throw new IllegalArgumentException("Native definition missing for "+key);columns.add(new Column(key,workbook.labels().getOrDefault(entry.getKey(),key),entry.getKey(),d.explanation(),d.required(),workbook.named("req",key),workbook.named("form_rg",key),workbook.allowed(type,key),workbook.aliases(key),workbook.validation(key),NativeBindings.forKey(key)));}
  String version=nativeVersion+":"+identifier;return new NativeTemplateContract(expectedMarket,expectedLanguage,type,nativeSchema,version,workbook.labelRow(),workbook.attributeRow(),workbook.dataRow(),List.copyOf(columns),workbook.conditionLists());
 }
 public long mappedCount(){return columns.stream().filter(c->c.binding().disposition().equals("MAPPED")).count();}
 public long unsupportedCount(){return columns.size()-mappedCount();}
}

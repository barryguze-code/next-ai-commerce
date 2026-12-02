package com.nextaicommerce.platform.skuhunter.nativeworkbook;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.XMLConstants;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;
import tools.jackson.databind.ObjectMapper;

/** Private account-scoped immutable source/blank library. No marketplace or workbook execution. */
public final class NativeTemplateLibrary {
 public record Key(UUID tenant,UUID store,String marketplace,String language,String productType,String schema,String version) {
  public Key {Objects.requireNonNull(tenant);Objects.requireNonNull(store);for(String s:List.of(marketplace,language,productType,schema,version))if(s==null||s.equals(".")||s.equals("..")||!s.matches("[A-Za-z0-9_.:-]{1,160}"))throw new IllegalArgumentException("Invalid library key.");}
 }
 public record Entry(Key key,String sourceName,String sourceSha256,String blankSha256,int removedPopulatedRows,boolean generatorReady,String sourceReference) {}
 private final Path root;private final ObjectMapper json=new ObjectMapper();
 public NativeTemplateLibrary(Path root){this.root=root.toAbsolutePath().normalize();}
 private Path directory(Key k){Path scope=root.resolve(k.tenant().toString()).resolve(k.store().toString()).normalize();Path result=scope.resolve(k.marketplace()).resolve(k.language()).resolve(k.productType()).resolve(k.schema()).resolve(k.version()).normalize();if(!result.startsWith(scope)||result.equals(scope))throw new IllegalArgumentException("Library path escapes account scope.");return result;}
 public synchronized Entry register(Key key,String name,byte[] source,String reference,boolean ready)throws IOException {
  if(name==null||!name.matches("[^/\\\\]{1,180}\\.xlsm")||reference==null||reference.isBlank())throw new IllegalArgumentException("Source name/reference required.");
  var workbook=new NativeWorkbook(source);var contract=NativeTemplateContract.inspect(workbook,key.productType(),key.marketplace(),key.language(),key.schema());
  if(!contract.version().equals(key.version()))throw new IllegalArgumentException("Native version differs from library key.");
  int populated=(int)workbook.rows().entrySet().stream().filter(e->e.getKey()>=contract.dataRow()&&e.getValue().values().stream().anyMatch(v->!v.isBlank())).count();
  byte[] blank=blank(source,contract.dataRow());var entry=new Entry(key,name,sha(source),sha(blank),populated,ready,reference);Path dir=directory(key);Files.createDirectories(dir);
  immutable(dir.resolve("source.xlsm"),source);immutable(dir.resolve("blank.xlsm"),blank);immutable(dir.resolve("index.json"),json.writerWithDefaultPrettyPrinter().writeValueAsBytes(entry));return entry;
 }
 public byte[] resolve(Key key)throws IOException {Path dir=directory(key);if(!Files.isRegularFile(dir.resolve("index.json")))throw new FileNotFoundException("No saved template for "+key.productType()+" / "+key.version()+"; request this exact template only.");var e=json.readValue(Files.readAllBytes(dir.resolve("index.json")),Entry.class);if(!e.key().equals(key))throw new IllegalArgumentException("Library account/key mismatch.");if(!e.generatorReady())throw new IllegalArgumentException("Saved template is inventory-only; mapping review required.");byte[] source=Files.readAllBytes(dir.resolve("source.xlsm")),blank=Files.readAllBytes(dir.resolve("blank.xlsm"));if(!sha(source).equals(e.sourceSha256())||!sha(blank).equals(e.blankSha256()))throw new IllegalArgumentException("Immutable library bytes changed.");var c=NativeTemplateContract.inspect(new NativeWorkbook(blank),key.productType(),key.marketplace(),key.language(),key.schema());if(!c.version().equals(key.version()))throw new IllegalArgumentException("Library native version changed.");return blank;}
 public byte[] generate(Key key,List<NativeInput> rows)throws IOException {byte[] blank=resolve(key);var c=NativeTemplateContract.inspect(new NativeWorkbook(blank),key.productType(),key.marketplace(),key.language(),key.schema());return new NativeWorkbookGenerator().generate(blank,c,rows);}
 private static void immutable(Path path,byte[] value)throws IOException {try{Files.write(path,value,StandardOpenOption.CREATE_NEW);}catch(FileAlreadyExistsException e){if(!Arrays.equals(Files.readAllBytes(path),value))throw new IllegalArgumentException("Existing library version differs; retain it and register a distinct native version.");}}
 public static String sha(byte[] b){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
 /** Keep one blank styled prototype; remove data hyperlinks and their unused relations. */
 public static byte[] cleanedMaster(byte[] source)throws IOException {return blank(source,new NativeWorkbook(source).dataRow());}
 static byte[] blank(byte[] source,int dataRow)throws IOException {
  var w=new NativeWorkbook(source);Document doc=NativeWorkbook.xml(w.required(w.templatePath));Element data=NativeWorkbook.elements(doc,"sheetData").getFirst(),prototype=null;var remove=new ArrayList<Element>();
  for(var row:NativeWorkbook.elements(data,"row"))if(Integer.parseInt(row.getAttribute("r"))>=dataRow){if(prototype==null)prototype=(Element)row.cloneNode(true);remove.add(row);}
  if(prototype==null)prototype=doc.createElementNS(NativeWorkbook.NS,"row");if(!NativeWorkbook.elements(prototype,"f").isEmpty())throw new IllegalArgumentException("Data-row formula needs reviewed translation.");
  for(var row:remove)data.removeChild(row);prototype.setAttribute("r",Integer.toString(dataRow));for(var cell:NativeWorkbook.elements(prototype,"c")){cell.setAttribute("r",cell.getAttribute("r").replaceAll("\\d+$","")+dataRow);while(cell.hasChildNodes())cell.removeChild(cell.getFirstChild());cell.removeAttribute("t");}data.appendChild(prototype);
  var sanitizedEntries=NativeDataLinks.remove(w,doc,dataRow);
  try{var tf=TransformerFactory.newInstance();tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET,"");var sheet=new ByteArrayOutputStream();tf.newTransformer().transform(new DOMSource(doc),new StreamResult(sheet));var out=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(out)){for(var e:sanitizedEntries.entrySet()){var z=new ZipEntry(e.getKey());z.setTime(0);zip.putNextEntry(z);zip.write(e.getKey().equals(w.templatePath)?sheet.toByteArray():e.getValue());zip.closeEntry();}}byte[] result=out.toByteArray();if(new NativeWorkbook(result).rows().entrySet().stream().anyMatch(e->e.getKey()>=dataRow&&e.getValue().values().stream().anyMatch(v->!v.isBlank())))throw new IllegalStateException("Blank master retains product values.");return result;}catch(TransformerException e){throw new IOException(e);}
 }
}

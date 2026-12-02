package com.nextaicommerce.platform.skuhunter.nativeworkbook;

import java.io.*;import java.util.*;import java.util.regex.*;import javax.xml.XMLConstants;import javax.xml.transform.*;import javax.xml.transform.dom.DOMSource;import javax.xml.transform.stream.StreamResult;import org.w3c.dom.*;

/** Removes source-listing hyperlinks only from replaced data cells; header/help links stay intact. */
final class NativeDataLinks {
 static Map<String,byte[]> remove(NativeWorkbook workbook,Document sheet,int firstDataRow){
  var entries=new LinkedHashMap<>(workbook.entries);var removed=new HashSet<String>();
  for(var link:NativeWorkbook.elements(sheet,"hyperlink")){
   String ref=link.getAttribute("ref");var m=Pattern.compile("[A-Z]+([1-9][0-9]*)(?::[A-Z]+([1-9][0-9]*))?").matcher(ref);
   if(!m.matches())throw new IllegalArgumentException("Unsupported native hyperlink range.");
   long first=Long.parseLong(m.group(1)),last=m.group(2)==null?first:Long.parseLong(m.group(2));
   if(last<first||last>1_048_576)throw new IllegalArgumentException("Invalid native hyperlink range.");
   if(last>=firstDataRow){if(first<firstDataRow)throw new IllegalArgumentException("Native hyperlink crosses header/data boundary.");removed.add(link.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships","id"));link.getParentNode().removeChild(link);}
  }
  for(var container:NativeWorkbook.elements(sheet,"hyperlinks"))if(NativeWorkbook.elements(container,"hyperlink").isEmpty())container.getParentNode().removeChild(container);
  String path=workbook.templatePath;int slash=path.lastIndexOf('/');String relPath=path.substring(0,slash)+"/_rels/"+path.substring(slash+1)+".rels";
  if(entries.containsKey(relPath)){
   var rels=NativeWorkbook.xml(entries.get(relPath));var used=new HashSet<String>();for(var link:NativeWorkbook.elements(sheet,"hyperlink"))used.add(link.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships","id"));
   boolean changed=false;for(var rel:NativeWorkbook.elements(rels,"Relationship"))if(rel.getAttribute("Type").endsWith("/hyperlink")&&removed.contains(rel.getAttribute("Id"))&&!used.contains(rel.getAttribute("Id"))){rel.getParentNode().removeChild(rel);changed=true;}
   if(changed)entries.put(relPath,serialize(rels));
  }
  return entries;
 }
 static byte[] serialize(Document doc){try{var tf=TransformerFactory.newInstance();tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET,"");var out=new ByteArrayOutputStream();tf.newTransformer().transform(new DOMSource(doc),new StreamResult(out));return out.toByteArray();}catch(TransformerException e){throw new IllegalArgumentException("Native hyperlink sanitation failed.",e);}}
}

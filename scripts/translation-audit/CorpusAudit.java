import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import com.example.limbuszhcn.container.*;
public class CorpusAudit {
 static final Pattern TOKEN=Pattern.compile("\\[([A-Za-z][A-Za-z0-9_]*)]");
 static Set<String> tokens(String s){var o=new TreeSet<String>();var m=TOKEN.matcher(s);while(m.find())o.add(m.group(1));return o;}
 static boolean metadataEqual(Object a,Object b,String field){
  if(a instanceof Number&&b instanceof Number)return new java.math.BigDecimal(a.toString()).compareTo(new java.math.BigDecimal(b.toString()))==0;
  if(a instanceof String&&b instanceof String&&TranslationTextPolicy.INSTANCE.isDisplayField(field))return true;
  if(a instanceof JSONObject l&&b instanceof JSONObject r){
   if(!l.keySet().equals(r.keySet()))return false;
   for(String key:l.keySet())if(!metadataEqual(l.get(key),r.get(key),key))return false;return true;
  }
  if(a instanceof JSONArray l&&b instanceof JSONArray r){
   if(l.length()!=r.length())return false;
   for(int i=0;i<l.length();i++){
    if(Set.of("successDesc","failureDesc","result").contains(field)&&l.get(i) instanceof String&&r.get(i) instanceof String)continue;
    if(!metadataEqual(l.get(i),r.get(i),""))return false;
   }return true;
  }return Objects.equals(a,b);
 }
 public static void main(String[] args)throws Exception{
  var src=Path.of(args[0]);var zh=Path.of(args[1]);var out=Path.of(args[2]);Files.createDirectories(out);
  var tables=Files.walk(zh).filter(p->p.toString().endsWith(".json")).sorted().toList();
  var records=new ArrayList<TranslationIndexRecord>();var tableReport=new JSONArray();
  var parseFailures=new JSONArray();var counts=new TreeMap<String,Integer>();
  for(var f:tables){String rel=zh.relativize(f).toString().replace('\\','/');String text=Files.readString(f);for(String loc:List.of("en","jp","kr")){
   String key=rel.contains("/")?rel.substring(0,rel.lastIndexOf('/')+1)+loc.toUpperCase()+"_"+f.getFileName():loc.toUpperCase()+"_"+rel;
   Path g=src.resolve(loc).resolve(key);var report=new JSONObject().put("table",rel).put("locale",loc);
   if(!Files.isRegularFile(g)){report.put("missingOriginal",true);tableReport.put(report);continue;}
   try{var p=TranslationJsonPairer.INSTANCE.pair("Localize/"+loc+"/"+key,Files.readString(g),text);records.addAll(p.getRecords());
    report.put("sourceFields",p.getSourceFields()).put("paired",p.getMatchedFields()).put("ready",p.getSufficientlyPaired());counts.merge(loc,p.getRecords().size(),Integer::sum);
   }catch(Exception e){report.put("error",e.toString());parseFailures.put(report);}
   tableReport.put(report);
  }}
  var names=new HashMap<String,Set<String>>();for(var r:records)if(r.getField().equals("name")&&r.getStableId()!=null&&(r.getStableId().startsWith("@buf:")||r.getStableId().startsWith("@battle-keyword:")))names.computeIfAbsent(r.getStableId().split(":",2)[1],k->new TreeSet<>()).add(r.getTranslation().trim());
  var legacy=new LegacyKeywordMarkup(records);var sourceLinks=new SourceKeywordLinks(records);var leaves=new JSONArray();var gaps=new TreeMap<String,Integer>();var scopes=new HashMap<String,List<TranslationIndexRecord>>();
  var invariants=new JSONArray();var enrichedCounts=new TreeMap<String,Integer>();
  var freshByLocale=new HashMap<String,FreshSkillMerges>();
  for(String loc:List.of("en","jp","kr"))freshByLocale.put(loc,new FreshSkillMerges());
  for(var r:records){if(!KeywordModelScope.INSTANCE.isPairedStatusField(r.getStableId(),r.getField()))continue;
   scopes.computeIfAbsent(r.getPath().replaceFirst("/(en|jp|kr)/(EN|JP|KR)_","/")+"\u001f"+r.getStableId()+"\u001f"+r.getField(),k->new ArrayList<>()).add(r);
  }
  for(var group:scopes.values()){
   var union=new TreeSet<String>();for(var r:group){var ids=tokens(SkillRichKeywordEvidence.INSTANCE.normalize(r.getSource()));ids.retainAll(names.keySet());union.addAll(ids);}
   for(var r:group){String restored=legacy.restoreLive(r);var missing=new TreeSet<>(union);missing.removeAll(tokens(SkillRichKeywordEvidence.INSTANCE.normalize(restored)));
    var visible=new TreeSet<String>();for(String id:missing)for(String n:names.getOrDefault(id,Set.of()))if(n.length()>1&&r.getTranslation().contains(n))visible.add(id);
    String locale=r.getPath().split("/")[1];if(!visible.isEmpty())gaps.merge(locale,1,Integer::sum);
    freshByLocale.get(locale).remember(r,restored);
    if(!restored.equals(r.getTranslation()))enrichedCounts.merge(locale,1,Integer::sum);
    var oldIds=tokens(SkillRichKeywordEvidence.INSTANCE.normalize(r.getTranslation()));
    var newIds=tokens(SkillRichKeywordEvidence.INSTANCE.normalize(restored));
    if(!newIds.containsAll(oldIds))invariants.put(new JSONObject().put("kind","authored_id_removed").put("path",r.getPath()).put("scope",r.getStableId()).put("field",r.getField()));
    var detail=new JSONObject().put("path",r.getPath()).put("scope",r.getStableId()).put("field",r.getField()).put("source",r.getSource()).put("raw",r.getTranslation()).put("output",restored).put("siblingIds",union).put("missingVisible",visible);
    if(!visible.isEmpty())detail.put("sourceEvidence",String.valueOf(sourceLinks.evidence(r)));
    leaves.put(detail);
   }
  }
  var retention=new TreeMap<String,Integer>();
  for(int i=0;i<leaves.length();i++){
   var r=leaves.getJSONObject(i);String loc=r.getString("path").split("/")[1],raw=r.getString("raw"),result=r.getString("output");
   if(!raw.equals(result)&&raw.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=2048&&result.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=2048
      &&!freshByLocale.get(loc).contains(r.getString("scope"),result,raw,r.getString("field")))retention.merge(loc,1,Integer::sum);
  }
  int mergeChecks=0;
  for(var f:tables){String rel=zh.relativize(f).toString().replace('\\','/');String text=Files.readString(f);for(String loc:List.of("en","jp","kr")){
   String key=rel.contains("/")?rel.substring(0,rel.lastIndexOf('/')+1)+loc.toUpperCase()+"_"+f.getFileName():loc.toUpperCase()+"_"+rel;
   Path g=src.resolve(loc).resolve(key);if(!Files.isRegularFile(g))continue;
   String original=Files.readString(g),path="Localize/"+loc+"/"+key;
   String merged=TranslationJsonPairer.INSTANCE.merge(path,original,text,legacy,null);
   if(merged!=null){mergeChecks++;if(!metadataEqual(new JSONTokener(original.replaceFirst("^\\uFEFF","")).nextValue(),new JSONTokener(merged).nextValue(),""))
    invariants.put(new JSONObject().put("kind","non_display_metadata_changed").put("path",path));}
  }}
  var summary=new JSONObject().put("translationTables",tables.size()).put("pairedFields",counts).put("records",records.size()).put("typedScopes",scopes.size()).put("typedLeaves",leaves.length()).put("mergedResourcesChecked",mergeChecks).put("missingVisibleCandidates",gaps).put("enrichedFields",enrichedCounts).put("freshRetentionMisses",retention).put("invariantFailures",invariants).put("parseFailures",parseFailures);
  Files.writeString(out.resolve("tables.json"),tableReport.toString(2));Files.writeString(out.resolve("leaves.json"),leaves.toString());Files.writeString(out.resolve("summary.json"),summary.toString(2));
  System.out.println(summary.toString(2));
 }
}

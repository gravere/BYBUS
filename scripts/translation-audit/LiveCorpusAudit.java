import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.json.*;
import kotlin.Unit;
import com.example.limbuszhcn.container.*;

/** Calls the production live loader for every installed source file. The caller
 * provides a private cache with patch-cache linked to the immutable release. */
public class LiveCorpusAudit {
 static String hash(byte[] data)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}
 public static void main(String[] args)throws Exception{
  var original=Path.of(args[0]);var release=Path.of(args[1]);var report=Path.of(args[2]);var cache=report.resolve("live-cache");
  var entries=new ArrayList<LiveTranslationStore.Entry>();
  for(var f:Files.walk(release).filter(p->p.toString().endsWith(".json")).sorted().toList()){
   String rel=release.relativize(f).toString().replace('\\','/');if(rel.startsWith("Info/"))continue;
   String key="jp/"+(rel.contains("/")?rel.substring(0,rel.lastIndexOf('/')+1):"")+"JP_"+f.getFileName();
   entries.add(new LiveTranslationStore.Entry(key,"patch-cache/"+rel,Files.size(f),hash(Files.readAllBytes(f))));
  }
  var stages=new TreeMap<String,Integer>();var counts=new TreeMap<String,Integer>();var failures=new JSONArray();var unresolved=new JSONArray();var partitions=new JSONArray();
  for(String loc:List.of("en","jp","kr")){
   var snapshot=new LiveTranslationStore.Snapshot("audit","0".repeat(64),entries,"0".repeat(64),1,27);
   var runtime=new LiveResourceTranslator(cache,snapshot,key->{try{return Files.readString(original.resolve(key));}catch(Exception e){return null;}},
    (table,stage,fields)->{stages.merge(stage,1,Integer::sum);return Unit.INSTANCE;});
   for(var f:Files.walk(original.resolve(loc)).filter(p->p.toString().endsWith(".json")).sorted().toList()){
    String relative=original.relativize(f).toString().replace('\\','/'),resource="Localize/"+relative,body=Files.readString(f);
    try{
     String merged=runtime.translate(resource,body);
     if(merged==null){unresolved.put(new JSONObject().put("path",resource));continue;}
     counts.merge(loc,1,Integer::sum);
     if(!CorpusAudit.metadataEqual(new JSONTokener(body.replaceFirst("^\\uFEFF","")).nextValue(),new JSONTokener(merged).nextValue(),""))
      failures.put(new JSONObject().put("path",resource).put("kind","non_display_metadata_changed"));
     String plain=relative.substring(3).replaceFirst("(^|/)(EN|JP|KR)_","$1");
     if(!Files.isRegularFile(release.resolve(plain)))partitions.put(new JSONObject().put("path",resource));
    }catch(Exception e){failures.put(new JSONObject().put("path",resource).put("error",e.toString()));}
   }
  }
  var summary=new JSONObject().put("mergedResources",counts).put("sourceEvidenceStages",stages).put("invariantFailures",failures)
   .put("consolidatedPartitions",partitions).put("nullResults",unresolved.length());
  Files.writeString(report.resolve("live-summary.json"),summary.toString(2));Files.writeString(report.resolve("live-null-results.json"),unresolved.toString(2));System.out.println(summary.toString(2));
 }
}

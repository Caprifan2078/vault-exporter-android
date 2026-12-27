import org.vault.exporter.*;
import org.json.*;
import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Regression checks for the pinned TDLib schema (commit ea3f69ce) and cursor edge cases. */
public final class TestPinnedTdlibSchema {
  static final char[] PASS="reproducible-test-passphrase".toCharArray();
  static void yes(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
  static Map<String,byte[]> unpack(byte[] blob)throws Exception{
    Map<String,byte[]> ret=new LinkedHashMap<>();
    try(ZipInputStream zip=new ZipInputStream(new ChunkedVault.Decrypt(new ByteArrayInputStream(blob),PASS))){
      ZipEntry entry;byte[] buf=new byte[65536];
      while((entry=zip.getNextEntry())!=null){
        ByteArrayOutputStream out=new ByteArrayOutputStream();int read;
        while((read=zip.read(buf))!=-1)out.write(buf,0,read);
        ret.put(entry.getName(),out.toByteArray());zip.closeEntry();
      }
    }
    return ret;
  }
  static Set<Long> messageIds(Map<String,byte[]> files)throws Exception{
    Set<Long> ids=new HashSet<>();
    for(Map.Entry<String,byte[]> file:files.entrySet()){
      if(!file.getKey().startsWith("messages/"))continue;
      for(String line:new String(file.getValue(),StandardCharsets.UTF_8).split("\n"))
        if(!line.isEmpty())ids.add(new JSONObject(line).getLong("id"));
    }
    return ids;
  }
  static int mediaCount(Map<String,byte[]> files){
    int n=0;
    for(String name:files.keySet())if(name.startsWith("media/")&&!name.endsWith("/"))n++;
    return n;
  }
  static JSONObject file(int id){
    return new JSONObject().put("id",id).put("remote",new JSONObject().put("unique_id","fake-"+id));
  }
  static JSONObject photo(int fileId){
    return new JSONObject().put("sizes",new JSONArray().put(
      new JSONObject().put("width",100).put("height",100).put("photo",file(fileId))));
  }
  static JSONObject sticker(int fileId){return new JSONObject().put("sticker",file(fileId));}
  static Map<String,byte[]> export(long[] ids,int pageSize,java.util.function.Consumer<TdGateway> setup,long chat)throws Exception{
    File root=Files.createTempDirectory("pinned-schema-").toFile();
    TdGateway td=new TdGateway(ids,root);
    if(pageSize>0)td.setPageSize(pageSize);
    setup.accept(td);
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    new ExportEngine(new Context(root),td,m->{}).export(chat,out,PASS);
    byte[] blob=out.toByteArray();
    int verified=ArchiveVerifier.verify(new ByteArrayInputStream(blob),PASS);
    Map<String,byte[]> files=unpack(blob);
    yes(verified==files.size(),"archive verifier entry count");
    return files;
  }
  public static void main(String[] args)throws Exception{
    // 1. History reaches the lowest possible message id 1 without stalling.
    {
      long[] ids={5,4,3,2,1};
      Map<String,byte[]> files=export(ids,2,td->{},777L);
      Set<Long> got=messageIds(files);
      yes(got.size()==5&&got.containsAll(Arrays.asList(5L,4L,3L,2L,1L)),"history ending at id 1: "+got);
      System.out.println("PASS history ends cleanly at message id 1");
    }
    // 2. Nested link preview media in pinned TDLib shape, plus a service message.
    {
      long[] ids={200000,199969,199938};
      Map<String,byte[]> files=export(ids,0,td->{
        JSONObject article=new JSONObject().put("@type","messageText")
          .put("text",new JSONObject().put("text","Article"))
          .put("link_preview",new JSONObject().put("has_large_media",true)
            .put("type",new JSONObject().put("@type","linkPreviewTypeArticle").put("photo",photo(502))));
        td.contentOverride(0,article);
        td.contentOverride(1,new JSONObject().put("@type","messageSupergroupChatCreate").put("title","Group"));
        JSONObject video=new JSONObject().put("video",file(503)).put("mime_type","video/mp4");
        JSONObject videoPreview=new JSONObject().put("@type","messageText")
          .put("text",new JSONObject().put("text","Video link"))
          .put("link_preview",new JSONObject().put("has_large_media",true)
            .put("type",new JSONObject().put("@type","linkPreviewTypeVideo").put("video",video)));
        td.contentOverride(2,videoPreview);
      },778L);
      yes(messageIds(files).size()==3,"3 messages");
      yes(mediaCount(files)==2,"2 preview media, got "+mediaCount(files));
      System.out.println("PASS nested link previews and service message exported");
    }
    // 3. Poll media, dice stickers (deduplicated) and live photo video.
    {
      long[] ids={500,400,300};
      Map<String,byte[]> files=export(ids,0,td->{
        JSONObject livePhoto=new JSONObject().put("@type","messagePhoto")
          .put("photo",photo(502))
          .put("video",new JSONObject().put("video",file(503)).put("mime_type","video/mp4"));
        td.contentOverride(0,livePhoto);
        JSONObject pollMedia=new JSONObject().put("@type","pollMediaDocument")
          .put("document",new JSONObject().put("document",file(506)).put("mime_type","application/pdf").put("file_name","poll.pdf"));
        JSONObject pollOption=new JSONObject().put("id","1").put("text",new JSONObject().put("text","Option")).put("media",pollMedia);
        JSONObject poll=new JSONObject().put("options",new JSONArray().put(pollOption));
        td.contentOverride(1,new JSONObject().put("@type","messagePoll").put("poll",poll));
        JSONObject diceState=new JSONObject().put("@type","diceStickersRegular").put("sticker",sticker(508));
        td.contentOverride(2,new JSONObject().put("@type","messageDice").put("initial_state",diceState).put("final_state",diceState));
      },779L);
      yes(messageIds(files).size()==3,"3 messages");
      yes(mediaCount(files)==4,"live photo 2 + poll 1 + dice 1, got "+mediaCount(files));
      System.out.println("PASS poll media, dice sticker dedup and live photo video exported");
    }
    // 4. Fileless service message types from the pinned schema must not stop the export.
    {
      long[] ids={900,800};
      Map<String,byte[]> files=export(ids,0,td->{
        td.contentOverride(0,new JSONObject().put("@type","messageForumTopicCreated").put("name","Topic"));
        td.contentOverride(1,new JSONObject().put("@type","messageChatSetMessageAutoDeleteTime").put("message_auto_delete_time",0));
      },780L);
      yes(messageIds(files).size()==2&&mediaCount(files)==0,"service messages");
      System.out.println("PASS service messages without files exported");
    }
    System.out.println("ALL PINNED TDLIB SCHEMA TESTS PASSED");
  }
}

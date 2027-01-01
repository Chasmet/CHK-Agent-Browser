import com.chk.agentbrowser.BrowserScripts;
import com.chk.agentbrowser.RelayPolicy;
public final class ScriptChecks {
    public static void main(String[] args) throws Exception {
        if(RelayPolicy.pollDelay(0,false)!=3000L || RelayPolicy.pollDelay(0,true)!=10000L)
            throw new AssertionError("Normal polling");
        if(RelayPolicy.pollDelay(0,false,true)!=1200L
            || RelayPolicy.pollDelay(0,true,true)!=10000L
            || RelayPolicy.pollDelay(4,false,true)!=RelayPolicy.pollDelay(4,false))
            throw new AssertionError("Foreground fast polling and bounded retry");
        for(int failures=1;failures<100;failures++){
            long delay=RelayPolicy.pollDelay(failures,false);
            if(delay<3000||delay>30000)throw new AssertionError("Retry bounds");
        }
        if(RelayPolicy.pollDelay(Integer.MAX_VALUE,false)>30000)
            throw new AssertionError("Retry overflow");
        if(!RelayPolicy.isTerminalResultStatus(404)||!RelayPolicy.isTerminalResultStatus(410)
            ||RelayPolicy.isTerminalResultStatus(503)||RelayPolicy.isTerminalResultStatus(401))
            throw new AssertionError("Expired result must not block polling; transient errors retry");
        java.nio.file.Path root=java.nio.file.Paths.get(args[0]);
        java.nio.file.Files.write(root.resolve("scroll-right.js"),BrowserScripts.scrollContainer("right",200,"#horizontal","").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("scroll-left.js"),BrowserScripts.scrollContainer("left",200,"#horizontal","").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("read.js"),BrowserScripts.readPage().getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("scroll-list.js"),
            BrowserScripts.scrollContainer("down",420,"","").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("scroll-until.js"),
            BrowserScripts.scrollContainer("down",420,"","Paname offi").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("type.js"),
            BrowserScripts.type("\"#target\"","\"hello\\nworld\"").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("select.js"),
            BrowserScripts.select("\"#select\"","\"b\"","\"\"",-1).getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("check.js"),
            BrowserScripts.check("\"#check\"",true).getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("checked.js"),BrowserScripts.checkedMatches("\"#check\"",true).getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("selected.js"),BrowserScripts.selectedMatches("\"#select\"","\"b\"","\"\"",-1).getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("file.js"),
            BrowserScripts.fileInfo("\"#file\"").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("exists.js"),
            BrowserScripts.exists("\"#target\"").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("status.js"),BrowserScripts.pageStatus().getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("native-target.js"),
            BrowserScripts.nativeFileTarget("\"#media\"").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("form-dynamic.js"),
            BrowserScripts.getForm().getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("file-receipt.js"),BrowserScripts.fileReceipt("\"#media\"").getBytes("UTF-8"));
        String fields="[{\"selector\":\"#target\",\"kind\":\"text\",\"value\":\"verified\"}]";
        java.nio.file.Files.write(root.resolve("form-fill.js"),BrowserScripts.formFields(fields,true).getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("form-verify.js"),BrowserScripts.formFields(fields,false).getBytes("UTF-8"));
        for (boolean checked : new boolean[]{true, false}) {
            String choice = "[{\"selector\":\"label:Non\",\"kind\":\"check\",\"value\":" + checked + "}]";
            for (boolean write : new boolean[]{true, false}) {
                java.nio.file.Files.write(root.resolve("radio-" + checked + "-" + write + ".js"),
                    BrowserScripts.formFields(choice, write).getBytes("UTF-8"));
            }
        }
        java.nio.file.Files.write(root.resolve("click-state.js"),
            BrowserScripts.clickState("\"#submit\"").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("background-tap.js"),
            BrowserScripts.backgroundTap(55,55,1000,1000,0,0,"\"button\"","\"Envoyer\"").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("semantic-click.js"),
            BrowserScripts.click("\"label:Envoyer\"").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("rich-lyrics-type.js"),
            BrowserScripts.type("\"label:Lyrics editor\"","\"ligne 1\\nligne 2\"").getBytes("UTF-8"));
        String lyricsSelector="\"label:Lyrics editor\"", lyricsValue="\"ligne 1\\nligne 2\"";
        String lyricsFields="[{\"selector\":"+lyricsSelector+",\"value\":"+lyricsValue+"}]";
        java.nio.file.Files.write(root.resolve("rich-lyrics-match.js"),
            BrowserScripts.valueMatches(lyricsSelector,lyricsValue).getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("rich-lyrics-fill.js"),
            BrowserScripts.formFields(lyricsFields,true).getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("rich-lyrics-verify.js"),
            BrowserScripts.formFields(lyricsFields,false).getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("youtube-menu-click.js"),
            BrowserScripts.click("\"label:Importer des vidéos\"").getBytes("UTF-8"));
        java.nio.file.Files.write(root.resolve("condition.js"),
            BrowserScripts.condition("\"#done\"","\"Saved successfully\"","\"/done\"").getBytes("UTF-8"));
    }
}

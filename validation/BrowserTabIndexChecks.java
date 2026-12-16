package com.chk.agentbrowser;

/** Run with BrowserTabIndex and BrowserPolicy on a Java 8+ JVM. */
public final class BrowserTabIndexChecks {
    private static int checked;
    private static void check(boolean ok,String name){
        if(!ok)throw new AssertionError(name);
        checked++;
    }
    public static void main(String[] args){
        String index=BrowserTabIndex.plain("Éditeur vidéo https://exemple.fr/Export Projets été");
        check(BrowserTabIndex.matches(index,BrowserTabIndex.terms("  EtE   EDITEUR  .FR ")),"accents, whitespace, order, host");
        check(BrowserTabIndex.matches(index,BrowserTabIndex.terms("E\u0301diteur")),"decomposed accent");
        check(BrowserTabIndex.matches(index,BrowserTabIndex.terms("")),"empty filter");
        check(!BrowserTabIndex.matches(index,BrowserTabIndex.terms("video hiver")),"require every term");
        check(!BrowserTabIndex.matches(index,BrowserTabIndex.terms(".*")),"do not execute regex");
        check(BrowserTabIndex.groupName(null).isEmpty(),"empty group");
        check(BrowserTabIndex.groupName("123456789012345678901234567890123").isEmpty(),"group length");
        BrowserTabIndex undo=new BrowserTabIndex();
        for(String url:new String[]{null,"file:///a","javascript:alert(1)","https://example.onion/","https://u:p@exemple.fr/"}){
            undo.remember(url,"Groupe");check(undo.last()==null,"reject "+url);
        }
        for(int i=1;i<=16;i++)undo.remember("https://example.com/"+i,"  groupe "+i+"  ");
        for(int i=16;i>8;i--){
            BrowserTabIndex.Closed item=undo.last();
            check(item!=null&&item.url.endsWith("/"+i)&&item.group.equals("groupe "+i),"undo order and group "+i);
            check(undo.last()==item,"peek preserves item on failure");
            undo.restored(item);
        }
        check(undo.last()==null,"only eight retained");
        undo.remember("https://example.com/","test");
        undo.clear();check(undo.last()==null,"history deletion");
        System.out.println("CHK browser tab checks passed: "+checked);
    }
}

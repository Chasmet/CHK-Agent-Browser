package com.chk.agentbrowser;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.regex.Pattern;

/** Search and bounded undo for the normal browsing session. No disk writes. */
final class BrowserTabIndex {
    static final int MAX_GROUP=32;
    private static final int MAX_CLOSED=8;
    private static final Pattern MARKS=Pattern.compile("\\p{M}+");
    private static final Pattern SPACES=Pattern.compile("\\s+");
    private final ArrayDeque<Closed> closed=new ArrayDeque<>();

    static final class Closed {
        final String url,group;
        Closed(String url,String group){this.url=url;this.group=group;}
    }
    void clear(){closed.clear();}
    Closed last(){return closed.peekFirst();}
    void restored(Closed item){closed.removeFirstOccurrence(item);}
    void remember(String url,String group){
        if(!BrowserPolicy.webUrl(url))return;
        if(closed.size()==MAX_CLOSED)closed.removeLast();
        closed.addFirst(new Closed(url,groupName(group)));
    }
    static String groupName(String name){
        String value=name==null?"":name.trim();
        return value.length()>MAX_GROUP?"":value;
    }
    static String plain(String value){
        return MARKS.matcher(Normalizer.normalize(value,Normalizer.Form.NFD)).replaceAll("")
            .toLowerCase(Locale.ROOT).trim();
    }
    static String[] terms(String value){return SPACES.split(plain(value));}
    static boolean matches(String index,String[] terms){
        for(String term:terms)if(!index.contains(term))return false;
        return true;
    }
}

package com.chk.agentbrowser;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only a strong validator on the exact same resource can authorize an append. */
final class RangeResponse {
    private static final Pattern STRONG = Pattern.compile("\"[!#-~]*\"");
    private static final Pattern RANGE = Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)",Pattern.CASE_INSENSITIVE);
    static final class Rejected extends IOException {
        Rejected(String reason){super(reason);}
    }
    private RangeResponse(){}
    static String strong(String value){
        return value!=null && value.length()<=1024 && STRONG.matcher(value).matches()?value:null;
    }
    static long count(String header)throws Rejected{
        if(header==null)return -1;
        try{
            if(header.matches("[0-9]+"))return Long.parseLong(header);
        }catch(NumberFormatException ignored){}
        throw new Rejected("Taille HTTP invalide.");
    }
    static long check(int status,String encoding,String length,String range,String etag,
                      long received,long previousTotal,String previousTag)throws Rejected{
        if(status!=200 && status!=206)throw new Rejected("Réponse HTTP "+status+". Vérifie le lien et la connexion au site.");
        if(encoding!=null && !"identity".equalsIgnoreCase(encoding.trim()))
            throw new Rejected("Compression HTTP incompatible avec la reprise. Utilise le mode Android.");
        long n=count(length);
        if(received==0){
            if(status!=200||range!=null)throw new Rejected("Le serveur a fourni un fichier partiel.");
            if(n>=0 && previousTotal>=0 && n!=previousTotal)throw new Rejected("La taille du fichier a changé.");
            return n<0?previousTotal:n;
        }
        if(status!=206||strong(previousTag)==null||!previousTag.equals(etag))
            throw new Rejected("Fichier modifié ou reprise refusée. Réessaie depuis le début.");
        Matcher m=RANGE.matcher(range==null?"":range);
        if(!m.matches())throw new Rejected("Plage d’octets absente ou invalide.");
        long first=count(m.group(1)),last=count(m.group(2)),total=count(m.group(3));
        if(first!=received||last<first||last!=total-1||previousTotal>=0&&previousTotal!=total||n>=0&&n!=total-first)
            throw new Rejected("Plage d’octets incohérente. Réessaie depuis le début.");
        return total;
    }
}

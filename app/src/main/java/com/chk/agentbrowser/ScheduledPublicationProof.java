package com.chk.agentbrowser;

import android.net.Uri;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** A schedule is confirmed only by one matching row on its actual listing page. */
final class ScheduledPublicationProof {
    private ScheduledPublicationProof(){}
    static boolean required(JSONObject job){
        return job.optString("platform").equals("tiktok")&&!job.optString("schedule_at").isEmpty();
    }
    private static String selector(JSONObject p,String key)throws Exception{
        String value=p.optString(key).trim();
        if(value.length()<2||value.length()>340)
            throw new Exception("Sélecteur de preuve manquant : "+key);
        return value;
    }
    static String page(String address){
        Uri u=Uri.parse(address==null?"":address);
        if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getPort()!=-1)return "";
        String path=u.getEncodedPath();
        if(path==null||path.length()<3)return "";
        return "https://"+u.getHost().toLowerCase(Locale.ROOT)+path.replaceFirst("/+$","");
    }
    static JSONObject prepare(JSONObject job,JSONObject args,String current)throws Exception{
        JSONObject p=args.optJSONObject("schedule_proof");
        if(p==null)throw new Exception("TikTok : schedule_proof doit décrire la ligne dans la liste des vidéos.");
        String url=page(p.optString("listing_url"));
        if(!PublicationJobs.validDestination("tiktok",url)||url.equals(page(current))
                ||!Uri.parse(url).getPath().matches("/tiktokstudio/(?:content|posts)(?:/[^/]+)*"))
            throw new Exception("URL exacte de la liste des vidéos TikTok Studio obligatoire, distincte du formulaire.");
        String account=job.optString("account").trim();
        if(!account.matches("@?[A-Za-z0-9._]{2,100}"))
            throw new Exception("Identifiant @ du compte TikTok obligatoire.");
        String caption=job.optString("caption").trim();
        if(caption.isEmpty())caption=job.optString("title").trim();
        // TikTok may render hashtags as separate DOM nodes. Anchor the row to the
        // meaningful caption prefix, not to the generic word "Scheduled".
        int hash=caption.indexOf('#');
        if(hash>=12)caption=caption.substring(0,hash).trim();
        if(caption.length()<12)throw new Exception("Légende distinctive (minimum 12 caractères) requise.");
        String when=job.getString("schedule_at");
        String offset=when.endsWith("Z")?"+00:00":when.substring(19);
        SimpleDateFormat parser=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ",Locale.US);
        parser.setLenient(false);
        Date date=parser.parse(when.substring(0,19)+offset.replace(":",""));
        TimeZone zone=TimeZone.getTimeZone("GMT"+offset);
        org.json.JSONArray dates=new org.json.JSONArray(),times=new org.json.JSONArray();
        for(String pattern:new String[]{"yyyy-MM-dd","dd/MM/yyyy","d/M/yyyy","d MMM yyyy","d MMMM yyyy",
                "d MMM","d MMMM","MMM d, yyyy","MMMM d, yyyy","MMM d","MMMM d","M/d/yyyy"}){
            for(Locale locale:new Locale[]{Locale.FRANCE,Locale.US}){
                SimpleDateFormat format=new SimpleDateFormat(pattern,locale);
                format.setTimeZone(zone);
                dates.put(format.format(date));
            }
        }
        for(String pattern:new String[]{"HH:mm","H'h'mm","H 'h' mm","h:mm a"}){
            SimpleDateFormat format=new SimpleDateFormat(pattern,Locale.US);
            format.setTimeZone(zone);
            times.put(format.format(date));
        }
        return new JSONObject().put("url",url).put("account",account)
            .put("account_selector",selector(p,"account_selector")).put("row_selector",selector(p,"row_selector"))
            .put("caption_selector",selector(p,"caption_selector")).put("status_selector",selector(p,"status_selector")).put("schedule_selector",selector(p,"schedule_selector"))
            .put("caption",caption).put("instant",date.getTime()).put("year",when.substring(0,4)).put("dates",dates).put("times",times);
    }
    private static String accountFunctions(){
        return ""
            +"const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&!e.closest('[hidden],[aria-hidden=true]');"
            +"const identities=Array.from(document.querySelectorAll(p.account_selector)).filter(visible);"
            +"const handle=p.account.replace(/^@/,'').toLowerCase();"
            +"const accountOK=e=>{const values=[e.innerText,e.getAttribute('aria-label'),e.getAttribute('title')];"
            +"if(values.some(x=>String(x||'').trim().replace(/^@/,'').toLowerCase()===handle))return true;"
            +"try{const u=new URL(e.href);return u.origin===location.origin&&u.pathname.replace(/\\/+$/,'').toLowerCase()==='/@'+handle}catch(x){return false}};"
            ;
    }
    static String accountScript(String selector,String account)throws Exception{
        return "(function(){try{const p="+new JSONObject().put("account_selector",selector)
            .put("account",account.trim())+";"+accountFunctions()
            +"return identities.length===1&&accountOK(identities[0])?'MATCH':'ACCOUNT_MISMATCH';"
            +"}catch(e){return 'ACCOUNT_CHECK_FAILED';}})()";
    }
    /** Read only; the rendered login, caption, status and time must identify the same post. */
    static String script(JSONObject p){
        return "("+rowScript(p)+"?'DONE':'WAIT')";
    }
    static String batchScript(org.json.JSONArray proofs){
        StringBuilder js=new StringBuilder("(function(){const rows=[");
        for(int i=0;i<proofs.length();i++){
            if(i>0)js.append(',');
            JSONObject proof=proofs.optJSONObject(i);
            js.append(proof==null?"null":rowScript(proof));
        }
        return js.append("];return JSON.stringify(rows.map((r,i)=>!r?'WAIT':"
            +"rows.some((q,j)=>i!==j&&q&&(r===q||r.contains(q)||q.contains(r)))?'AMBIGUOUS':'DONE'));})()").toString();
    }
    private static String rowScript(JSONObject p){
        return "(function(){try{const p="+p.toString()+";"
            +"if(location.origin+location.pathname.replace(/\\/+$/,'')!==p.url)return null;"
            +"const norm=s=>String(s||'').normalize('NFD').replace(/[\\u0300-\\u036f]/g,'').toLowerCase().replace(/\\./g,'').replace(/\\s+/g,' ').trim();"
            +"const boundary=c=>!c||!/[a-z0-9_.]/.test(c);"
            +"const has=(text,value)=>{let from=0,valueNorm=norm(value);if(!valueNorm)return false;while(true){const i=text.indexOf(valueNorm,from);"
            +"if(i<0)return false;if(boundary(text[i-1])&&boundary(text[i+valueNorm.length]))return true;from=i+1}};"
            +accountFunctions()
            +"if(identities.length!==1||!accountOK(identities[0]))return null;"
            // Existing receipts store the local 24-hour time first. Compare the
            // complete clock including its meridiem, never a prefix of a PM time.
            +"const clockOK=s=>{const clocks=Array.from(s.matchAll(/\\b(\\d{1,2})\\s*[:h]\\s*(\\d{2})(?::(\\d{2}))?(?:\\s*([ap])\\s*m)?\\b/g));"
            +"if(clocks.length!==1)return false;const [,hour,minute,seconds,meridiem]=clocks[0];"
            +"let h=Number(hour);if(meridiem){if(h<1||h>12)return false;h=h%12+(meridiem==='p'?12:0);}"
            +"return h<24&&Number(minute)<60&&(!seconds||seconds==='00')&&String(h).padStart(2,'0')+':'+minute===p.times[0];};"
            // Both French and US dates are possible. A slash date with two
            // distinct fields <= 12 cannot prove which day was scheduled.
            +"const dateOK=s=>{const numeric=Array.from(s.matchAll(/\\b(\\d{1,2})\\/(\\d{1,2})\\/(\\d{4})\\b/g));"
            +"if(!numeric.length)return p.dates.some(d=>has(s,d));if(numeric.length!==1)return false;"
            +"const [,first,second,year]=numeric[0],a=Number(first),b=Number(second);"
            +"if(!a||!b||(a<=12&&b<=12&&a!==b))return false;"
            +"const day=Math.max(a,b),month=Math.min(a,b);"
            +"return p.dates.includes(year+'-'+String(month).padStart(2,'0')+'-'+String(day).padStart(2,'0'));};"
            +"const rows=document.querySelectorAll(p.row_selector);if(rows.length>500)return null;let match=null;"
            +"for(const el of rows){if(!visible(el)||el.matches('html,body,main,table,tbody,ul,[role=table],[role=list],[role=grid]'))continue;"
            +"const state=Array.from(el.querySelectorAll(p.status_selector)).filter(visible);"
            +"const caption=Array.from(el.querySelectorAll(p.caption_selector)).filter(visible);"
            +"const date=Array.from(el.querySelectorAll(p.schedule_selector)).filter(visible);"
            +"if(state.length!==1||date.length!==1||caption.length!==1||!has(norm(caption[0].innerText),p.caption)"
            +"||!['programme','programmee','scheduled','planifie','planifiee'].includes(norm(state[0].innerText)))continue;"
            +"const times=[date[0],...date[0].querySelectorAll('time[datetime]')];"
            +"const machine=times.filter(t=>visible(t)&&"
            +"/(?:Z|[+-]\\d{2}:?\\d{2})$/i.test(t.getAttribute('datetime')));"
            +"if(machine.length){if(machine.length===1&&Date.parse(machine[0].getAttribute('datetime'))===p.instant){if(match)return null;match=el;}continue;}"
            +"const s=norm(date[0].innerText),years=s.match(/\\b[12][0-9]{3}\\b/g)||[];"
            +"if((years.length?years.every(y=>y===p.year):p.year===String(new Date().getFullYear()))"
            +"&&dateOK(s)&&clockOK(s)){if(match)return null;match=el;}}"
            +"return match;}catch(e){return null;}})()";
    }
}

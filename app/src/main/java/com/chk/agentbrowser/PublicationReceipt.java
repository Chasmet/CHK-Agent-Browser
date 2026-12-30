package com.chk.agentbrowser;

import org.json.JSONObject;

/** Reports separate sources of evidence. A site's progress is never a schedule receipt. */
final class PublicationReceipt {
    private PublicationReceipt(){}

    static String uploadObservationScript(String selector){
        return "(function(){try{const s="+JSONObject.quote(selector)+";"
            +"const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&!e.closest('[hidden],[aria-hidden=true]');"
            +"const es=Array.from(document.querySelectorAll(s)).filter(visible);"
            +"const out={state:'not_observed',percent:null,page_visibility:document.visibilityState};"
            +"if(es.length!==1){if(es.length>1)out.state='ambiguous';return JSON.stringify(out)};"
            +"const e=es[0],txt=String(e.innerText||e.getAttribute('aria-valuetext')||'').trim();"
            +"const value=e.getAttribute('aria-valuenow'),max=e.getAttribute('aria-valuemax');let percent=null;"
            +"if(e.tagName==='PROGRESS'&&e.hasAttribute('value')&&Number.isFinite(e.value)&&e.max>0)percent=e.value/e.max*100;"
            +"else if(value!==null&&value.trim()!==''&&Number.isFinite(Number(value))&&Number(max||100)>0){"
            +"const min=Number(e.getAttribute('aria-valuemin')||0),hi=Number(max||100);"
            +"if(Number.isFinite(min)&&hi>min)percent=(Number(value)-min)/(hi-min)*100;}"
            +"else{const found=Array.from(txt.matchAll(/(?:^|[^0-9.,+-])([0-9]{1,3}(?:[.,][0-9]+)?)\\s*%/g));"
            +"if(found.length===1)percent=Number(found[0][1].replace(',','.'));}"
            +"if(percent!==null&&(!Number.isFinite(percent)||percent<0||percent>100))percent=null;"
            +"const normalize=t=>t.normalize('NFD').replace(/[\\u0300-\\u036f]/g,'').toLowerCase().replace(/\\s+/g,' ');"
            +"const norm=normalize(txt);"
            // A transfer can fail AFTER 100%. The visible status or accessible
            // label takes precedence over a stale progress bar in the same control.
            +"const failed=/(?:^|[%:·–—-]\\s*)(?:(?:upload|processing) (?:failed|error|cancell?ed)|(?:echec|erreur) (?:du |de |de l['’])(?:televersement|traitement|envoi|importation|telechargement)|(?:le |l['’])?(?:televersement|traitement|envoi|importation|telechargement) (?:a )?(?:annulee?|echouee?))\\b/;"
            +"out.percent=percent;"
            +"if(failed.test(norm)||failed.test(normalize(e.getAttribute('aria-valuetext')||'')))out.state='error_observed';"
            +"else if(percent===0)out.state='zero_percent_observed';"
            +"else if(percent!==null)out.state=percent<100?'progress_observed':'progress_completed_displayed';"
            +"else if(/^(?:processing|uploading|traitement en cours|televersement en cours|importation en cours|envoi en cours)(?:[\\s.!:]|$)/.test(norm))out.state='processing_observed';"
            +"return JSON.stringify(out);"
            +"}catch(e){return JSON.stringify({state:'not_observed',percent:null});}})()";
    }

    static JSONObject status(JSONObject job,JSONObject nativeUpload,JSONObject site,boolean foreground,boolean tabShown)throws Exception{
        String journal=job.optString("status");
        boolean strict=ScheduledPublicationProof.required(job);
        boolean scheduled=strict&&"schedule_browser_confirmed".equals(journal)
                &&job.optJSONObject("schedule_proof")!=null&&job.optBoolean("remote_verified",false);
        boolean submitted="click_pending".equals(journal)||"uncertain".equals(journal)||journal.endsWith("browser_confirmed");
        String siteState=site.optString("state","not_observed");
        String nativeState=nativeUpload==null?"not_requested":nativeUpload.optString("state","not_observed");
        String guidance;
        if(scheduled)guidance="Créneau confirmé précédemment dans une ligne TikTok Studio. Ce n'est pas une confirmation de diffusion.";
        else if("zero_percent_observed".equals(siteState))
            guidance=(!foreground||!tabShown||"hidden".equals(site.optString("page_visibility")))
                ?"Le site affiche 0 %. Ramener CHK et l'onglet au premier plan, attendre puis relire. Ne pas relancer l'envoi."
                :"Le site affiche 0 %. Attendre puis relire le site. Aucun téléversement accepté ni aucune programmation n'est prouvé.";
        else if("progress_completed_displayed".equals(siteState))
            guidance="Le site affiche 100 %. Cela ne confirme ni la fin du traitement, ni la programmation ; vérifier la liste du site.";
        else if("progress_observed".equals(siteState)||"processing_observed".equals(siteState))
            guidance="Le site affiche un transfert ou un traitement en cours. Attendre et relire, sans renvoyer le fichier.";
        else if("error_observed".equals(siteState))
            guidance="Le site affiche une erreur. Inspecter le formulaire et le reçu avant toute reprise ; aucun envoi automatique.";
        else if(submitted)guidance="Tentative journalisée. Relire la liste avant toute décision ; ne pas répéter le clic.";
        else if("selected".equals(nativeState))guidance="Le champ du navigateur a reçu les fichiers ; le site n'a pas confirmé leur téléversement.";
        else guidance="Aucune programmation confirmée.";
        return new JSONObject().put("id",job.optString("id")).put("status",journal)
            .put("action_sent",job.opt("action_sent")==null?JSONObject.NULL:job.opt("action_sent"))
            .put("submit_attempt_journaled",submitted).put("retry_command",false)
            .put("schedule_verified",scheduled).put("schedule_evidence",scheduled?"previous_listing_row":"none")
            .put("schedule_at",job.optString("schedule_at")).put("upload_receipt_state",nativeState)
            .put("file_selected","selected".equals(nativeState))
            .put("site_upload_observation",site).put("site_upload_verified",false)
            .put("android_foreground",foreground).put("tab_shown",tabShown).put("guidance",guidance);
    }
}

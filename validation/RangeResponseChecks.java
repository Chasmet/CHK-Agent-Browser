package com.chk.agentbrowser;

/** No Internet access. The append decision must reject inconsistent HTTP metadata. */
public final class RangeResponseChecks {
    private static final String TAG="\"v1\"";
    private static void reject(int status,String encoding,String length,String range,String tag,
                               long pos,long total,String previous)throws Exception{
        try{
            RangeResponse.check(status,encoding,length,range,tag,pos,total,previous);
            throw new AssertionError("Unexpectedly accepted "+status+" "+range);
        }catch(RangeResponse.Rejected expected){}
    }
    private static void equal(long expected,long actual){
        if(expected!=actual)throw new AssertionError("Expected "+expected+" got "+actual);
    }
    public static void main(String[] args)throws Exception{
        String range="bytes 100-199/200";
        equal(200,RangeResponse.check(200,null,"200",null,null,0,-1,null));
        equal(-1,RangeResponse.check(200,null,null,null,null,0,-1,null));
        equal(200,RangeResponse.check(206,"identity","100",range,TAG,100,200,TAG));
        equal(200,RangeResponse.check(206,null,null,range,TAG,100,-1,TAG));
        equal(6000000000L,RangeResponse.check(206,null,"3000000000","bytes 3000000000-5999999999/6000000000",TAG,3000000000L,-1,TAG));
        reject(206,null,"100",range,TAG,0,200,null);
        reject(200,null,"200",null,TAG,100,200,TAG);
        reject(206,null,"100",range,null,100,200,TAG);
        reject(206,null,"100",range,"\"v2\"",100,200,TAG);
        reject(206,null,"100",range,"W/"+TAG,100,200,"W/"+TAG);
        reject(206,null,"100",range,TAG,100,300,TAG);
        reject(206,null,"100","bytes 99-199/200",TAG,100,200,TAG);
        reject(206,null,"100","bytes 100-198/200",TAG,100,200,TAG);
        reject(206,null,"100","bytes 100-199/*",TAG,100,200,TAG);
        reject(206,null,"99",range,TAG,100,200,TAG);
        reject(206,"gzip","100",range,TAG,100,200,TAG);
        reject(206,null,"100",null,TAG,100,200,TAG);
        reject(416,null,null,null,TAG,100,200,TAG);
        reject(200,null,"200",null,null,0,100,null);
        reject(200,null,"999999999999999999999999",null,null,0,-1,null);
        System.out.println("RangeResponse: 20 checks passed");
    }
}

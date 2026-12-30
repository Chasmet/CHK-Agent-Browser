package com.chk.agentbrowser;

import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Main-thread waiters. One navigation per tab, one deadline per command. */
final class BrowserLoadQueue<T> {
    interface Timer {
        void schedule(Runnable timer);
        void remove(Runnable timer);
    }
    interface Failure { void reject(String reason); }
    private final Timer timer;
    private final IdentityHashMap<T,Load> loads=new IdentityHashMap<>();

    BrowserLoadQueue(Timer timer){this.timer=timer;}
    private final class Load {
        final long document;
        final ArrayList<Waiter> waiters=new ArrayList<>();
        Load(long document){this.document=document;}
    }
    private final class Waiter implements Runnable {
        final Load load;
        final Runnable task;
        final Failure failure;
        Waiter(Load load,Runnable task,Failure failure){
            this.load=load;this.task=task;this.failure=failure;
        }
        @Override public void run(){
            if(load.waiters.remove(this))
                failure.reject("Chargement non confirmé dans le délai. Aucune action envoyée.");
        }
    }
    boolean loading(T tab){return loads.containsKey(tab);}
    void begin(T tab,long document){
        Load previous=loads.put(tab,new Load(document));
        if(previous!=null)reject(previous,"Navigation remplacée. Aucune action envoyée.");
    }
    // A command may arrive between loadUrl() and the first onPageStarted().
    void started(T tab,long document){
        Load load=loads.get(tab);
        if(load==null||load.document!=document)begin(tab,document);
    }
    long expected(T tab,long fallback){
        Load load=loads.get(tab);
        return load==null?fallback:load.document;
    }
    void submit(T tab,Runnable task,Failure failure){
        Load load=loads.get(tab);
        if(load==null){task.run();return;}
        Waiter waiter=new Waiter(load,task,failure);
        load.waiters.add(waiter);timer.schedule(waiter);
    }
    void ready(T tab,long document){
        Load load=loads.get(tab);
        if(load==null||load.document!=document)return;
        loads.remove(tab);
        for(Waiter waiter:new ArrayList<>(load.waiters)){
            load.waiters.remove(waiter);timer.remove(waiter);
            if(loading(tab))waiter.failure.reject("Navigation remplacée. Aucune action envoyée.");
            else waiter.task.run();
        }
    }
    private void reject(Load load,String reason){
        for(Waiter waiter:new ArrayList<>(load.waiters)){
            load.waiters.remove(waiter);timer.remove(waiter);waiter.failure.reject(reason);
        }
    }
    void deselect(T tab){
        Load load=loads.get(tab);
        if(load!=null)reject(load,"Onglet sélectionné modifié. Aucune action envoyée.");
    }
    void cancel(T tab,String reason){
        Load load=loads.remove(tab);
        if(load!=null)reject(load,reason);
    }
    void close(){
        for(T tab:new ArrayList<>(loads.keySet()))cancel(tab,"Session remplacée. Aucune action envoyée.");
    }
}

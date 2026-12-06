package app.New;

import android.app.Instrumentation;
import app.New.discovery.*;
import java.util.*;
import java.util.function.BiConsumer;
import static app.New.Models.*;

/** Current source defaults and durable choices on a fresh database. */
final class SourceExpansionProbe {
    static void run(Instrumentation test,BiConsumer<Boolean,String> check)throws Exception{
        String name="test-source-defaults-"+UUID.randomUUID()+".db";
        try{
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                for(Source source:List.of(Source.ITHOME,Source.THEPAPER,Source.BBC,Source.SOLIDOT,
                        Source.INFOQ,Source.QBITAI,Source.LEIPHONE_AI,Source.AASTOCKS,Source.HK01_FINANCE)){
                    check.accept(store.sourceState(source).getBoolean("enabled"),source.name()+" starts enabled");
                }
                store.enable(Source.WEIBO,false);
                store.enable(Source.INFOQ,false);
                store.feedback("keep-less","LESS","source","V2EX",100,null,"",Source.V2EX);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                check.accept(!store.sourceState(Source.WEIBO).getBoolean("enabled")
                        &&!store.sourceState(Source.INFOQ).getBoolean("enabled"),"disabled sources stay disabled on reopen");
                check.accept(store.activeFeedback(101).length()==1,"explicit platform feedback survives reopening");
            }
        }finally{test.getTargetContext().deleteDatabase(name);}
    }

}

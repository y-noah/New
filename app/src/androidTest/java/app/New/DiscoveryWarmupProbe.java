package app.New;

import java.lang.reflect.Field;
import java.util.List;
import app.New.Models.Item;

/** Reflection is confined to the discovery tests. MainActivity still owns one ArticlePreloader. */
final class DiscoveryWarmupProbe {
    private DiscoveryWarmupProbe(){}
    private static final Field OWNER=field(DiscoveryController.class,"preloader");
    private static final Field NATIVE=field(DiscoveryWarmup.class,"nativeReader");
    private static final Field SEARCH=field(DiscoveryWarmup.class,"searchReader");
    private static final Field WEB=field(DiscoveryWarmup.class,"webReader");
    private static final Field LOADER=field(ArticlePreloader.class,"loader");

    private static Field field(Class<?> type,String name){
        try{
            Field field=type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        }catch(ReflectiveOperationException ex){throw new IllegalStateException(ex);}
    }

    private static Object read(Field field,Object owner){
        try{return field.get(owner);}
        catch(IllegalAccessException ex){throw new IllegalStateException(ex);}
    }

    private static DiscoveryWarmup warmup(DiscoveryController controller){
        return (DiscoveryWarmup)read(OWNER,controller);
    }

    static ArticlePreloader nativeReader(DiscoveryController controller){
        return (ArticlePreloader)read(NATIVE,warmup(controller));
    }

    private static ArticlePreloader webReader(DiscoveryController controller){
        return (ArticlePreloader)read(WEB,warmup(controller));
    }

    static boolean busy(DiscoveryController controller){
        return nativeReader(controller).busy()||webReader(controller).busy()||((ArticlePreloader)read(SEARCH,warmup(controller))).busy();
    }

    static boolean usesProductionLoaders(DiscoveryController controller){
        return read(LOADER,nativeReader(controller))==null&&read(LOADER,webReader(controller))==null&&read(LOADER,read(SEARCH,warmup(controller)))==null;
    }

    static void offer(DiscoveryController controller,Item item){
        warmup(controller).offer(List.of(item),1,List.of());
    }

    static void installNative(DiscoveryController controller,ArticlePreloader reader){
        install(controller,NATIVE,reader);
    }

    static void installWeb(DiscoveryController controller,ArticlePreloader reader){
        install(controller,WEB,reader);
    }

    private static void install(DiscoveryController controller,Field slot,ArticlePreloader reader){
        DiscoveryWarmup owner=warmup(controller);
        ((ArticlePreloader)read(slot,owner)).close();
        try{slot.set(owner,reader);}
        catch(IllegalAccessException ex){throw new IllegalStateException(ex);}
    }
}

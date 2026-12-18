package app.New.discovery;

import app.New.Models.Source;
import java.util.*;

/** Supply-independent source shares, followed by source-local relevance/history order. */
public final class FeedSourceBalance {
    private FeedSourceBalance(){}
    private static final int ROTATE_AFTER_MISSED_PAGES=3;

    /** Choose the front page from bodies already admitted by the caller. */
    static List<FeedStore.Row> orderAdmission(List<FeedStore.Row> rows,
            long turn,Map<Source,Long> lastShown){
        return orderAdmission(rows,turn,lastShown,Collections.emptySet());
    }
    static List<FeedStore.Row> orderAdmission(List<FeedStore.Row> rows,
            long turn,Map<Source,Long> lastShown,Set<Source> quiet){
        Map<Source,List<FeedStore.Row>> bySource=new EnumMap<>(Source.class);
        Map<Source,DoubleSummaryStatistics> metrics=new EnumMap<>(Source.class);
        Map<FeedStore.Row,Double> corrections=new HashMap<>();
        for(FeedStore.Row row:rows){
            Source source=row.candidate.source;
            bySource.computeIfAbsent(source,ignored->new ArrayList<>()).add(row);
            double value=SourceHeat.metric(row.candidate);
            if(Double.isNaN(value))continue;
            corrections.put(row,value);
            metrics.computeIfAbsent(source,ignored->new DoubleSummaryStatistics()).accept(value);
        }
        if(bySource.size()<2)return rows;
        corrections.replaceAll((row,value)->SourceHeat.relativeMetric(value,metrics.get(row.candidate.source)));

        Map<Source,ArrayDeque<FeedStore.Row>> queues=new EnumMap<>(Source.class);
        Map<FeedStore.Row,Integer> position=new HashMap<>();
        for(int index=0;index<rows.size();index++)position.put(rows.get(index),index);
        for(Map.Entry<Source,List<FeedStore.Row>> entry:bySource.entrySet()){
            List<FeedStore.Row> local=entry.getValue();
            Map<FeedStore.Row,Integer> localPosition=new HashMap<>();
            for(int index=0;index<local.size();index++)localPosition.put(local.get(index),index);
            // A measured local spike can move past its neighbor, while the ranked queue remains the baseline.
            local.sort(Comparator.comparingDouble(row->localPosition.get(row)-corrections.getOrDefault(row,0.0)));
            queues.put(entry.getKey(),new ArrayDeque<>(local));
        }

        List<FeedStore.Row> page=new ArrayList<>();
        Map<Source,Integer> emitted=new EnumMap<>(Source.class);
        while(page.size()<FeedBatch.SIZE&&!queues.isEmpty()){
            Source bestSource=null;
            long bestWait=-1;
            double bestScore=Double.NEGATIVE_INFINITY;
            int bestPosition=Integer.MAX_VALUE;
            for(Map.Entry<Source,ArrayDeque<FeedStore.Row>> entry:queues.entrySet()){
                Source source=entry.getKey();
                FeedStore.Row row=entry.getValue().peek();
                int used=emitted.getOrDefault(source,0);
                long missed=turn-lastShown.getOrDefault(source,0L);
                long wait=used==0&&missed>=ROTATE_AFTER_MISSED_PAGES?missed:0;
                double heat=1+0.30*SourceHeat.strength(row.candidate)+0.15*corrections.getOrDefault(row,0.0);
                double score=heat*weight(source,quiet)/(1+used);
                int index=position.get(row);
                if(wait>bestWait||wait==bestWait&&(score>bestScore||score==bestScore&&index<bestPosition)){
                    bestSource=source;bestWait=wait;bestScore=score;bestPosition=index;
                }
            }
            ArrayDeque<FeedStore.Row> chosen=queues.get(bestSource);
            page.add(chosen.remove());
            emitted.merge(bestSource,1,Integer::sum);
            if(chosen.isEmpty())queues.remove(bestSource);
        }
        Set<FeedStore.Row> selected=new HashSet<>(page);
        for(FeedStore.Row row:rows)if(!selected.contains(row))page.add(row);
        return page;
    }
    /** Once membership is fixed, distribute its actual source totals across the
     * whole window. Reallocating equal shares per page would exhaust small
     * sources first and leave the large source as an all-source final page. */
    public static List<FeedStore.Row> spread(List<FeedStore.Row> rows){
        Map<Source,ArrayDeque<FeedStore.Row>> queues=new EnumMap<>(Source.class);
        Map<Source,Integer> totals=new EnumMap<>(Source.class),used=new EnumMap<>(Source.class),first=new EnumMap<>(Source.class);
        for(int n=0;n<rows.size();n++){
            FeedStore.Row row=rows.get(n);Source source=row.candidate.source;
            queues.computeIfAbsent(source,k->new ArrayDeque<>()).add(row);totals.merge(source,1,Integer::sum);first.putIfAbsent(source,n);
        }
        List<FeedStore.Row> result=new ArrayList<>();
        while(!queues.isEmpty()){
            Source chosen=null;double earliest=Double.MAX_VALUE;int position=Integer.MAX_VALUE;
            for(Source source:queues.keySet()){
                double due=(used.getOrDefault(source,0)+0.5)/totals.get(source);
                if(due<earliest||due==earliest&&first.get(source)<position){chosen=source;earliest=due;position=first.get(source);}
            }
            ArrayDeque<FeedStore.Row> queue=queues.get(chosen);result.add(queue.remove());used.merge(chosen,1,Integer::sum);if(queue.isEmpty())queues.remove(chosen);
        }
        return result;
    }
    public static List<FeedStore.Row> arrange(List<FeedStore.Row> rows){return arrange(rows,0);}
    public static List<FeedStore.Row> arrange(List<FeedStore.Row> rows,long turn){
        return arrange(rows,turn,Collections.emptySet());
    }
    private static double weight(Source source,Set<Source> quiet){return quiet.contains(source)?0.5:1;}
    static List<FeedStore.Row> arrange(List<FeedStore.Row> rows,long turn,Set<Source> quiet){
        List<FeedStore.Row> result=new ArrayList<>();
        Map<Source,ArrayDeque<Integer>> queues=new EnumMap<>(Source.class);
        for(int n=0;n<rows.size();n++)queues.computeIfAbsent(rows.get(n).candidate.source,k->new ArrayDeque<>()).add(n);
        while(!queues.isEmpty()){
            int remaining=0;for(ArrayDeque<Integer> queue:queues.values())remaining+=queue.size();
            int slots=Math.min(FeedBatch.SIZE-result.size()%FeedBatch.SIZE,remaining);
            Map<Source,Integer> quotas=allocate(queues,slots,turn+result.size()/FeedBatch.SIZE,quiet);
            Map<Source,Integer> emitted=new EnumMap<>(Source.class);
            for(int slot=0;slot<slots;slot++){
                Source chosen=null;double best=Double.MAX_VALUE;int first=Integer.MAX_VALUE;
                for(Map.Entry<Source,Integer> entry:quotas.entrySet()){
                    Source source=entry.getKey();int used=emitted.getOrDefault(source,0),quota=entry.getValue();if(used>=quota)continue;
                    double due=(used+0.5)/quota;int position=queues.get(source).peek();
                    if(due<best||due==best&&position<first){chosen=source;best=due;first=position;}
                }
                ArrayDeque<Integer> queue=queues.get(chosen);result.add(rows.get(queue.remove()));emitted.merge(chosen,1,Integer::sum);
                if(queue.isEmpty())queues.remove(chosen);
            }
        }
        return result;
    }
    private static Map<Source,Integer> allocate(Map<Source,ArrayDeque<Integer>> queues,int slots,long turn,Set<Source> quiet){
        Map<Source,Integer> quotas=new EnumMap<>(Source.class);
        Set<Source> sources=EnumSet.copyOf(queues.keySet());
        int left=slots;
        double total=0;for(Source source:sources)total+=weight(source,quiet);
        // Water-fill only when a source cannot supply its share. Pool length is
        // a capacity bound, never a source's weight or a popularity signal.
        while(!sources.isEmpty()){
            double share=left/total;List<Source> shortSources=new ArrayList<>();
            for(Source source:sources)if(queues.get(source).size()<share*weight(source,quiet))shortSources.add(source);
            if(shortSources.isEmpty())break;
            for(Source source:shortSources){int size=queues.get(source).size();quotas.put(source,size);left-=size;total-=weight(source,quiet);sources.remove(source);}
        }
        if(left==0)return quotas;
        double fractionSum=0;int extra=left;
        Map<Source,Double> fractions=new EnumMap<>(Source.class);
        for(Source source:sources){
            double share=left*weight(source,quiet)/total;
            int base=(int)Math.floor(share);quotas.put(source,base);extra-=base;
            fractions.put(source,share-base);fractionSum+=share-base;
        }
        // Systematic fractional allocation keeps the batch exact and rotates
        // indivisible slots across actual presentations, including small shares.
        double phase=(0.5+Math.floorMod(turn,1_000_003L)*0.6180339887498949)%1;
        Iterator<Map.Entry<Source,Double>> iterator=fractions.entrySet().iterator();Map.Entry<Source,Double> current=iterator.hasNext()?iterator.next():null;
        double end=current==null?0:current.getValue();
        for(int n=0;n<extra;n++){
            double point=(n+phase)*fractionSum/extra;
            while(point>=end&&iterator.hasNext()){current=iterator.next();end+=current.getValue();}
            quotas.merge(current.getKey(),1,Integer::sum);
        }
        return quotas;
    }
}

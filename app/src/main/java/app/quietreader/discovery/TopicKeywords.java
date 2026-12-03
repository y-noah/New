package app.quietreader.discovery;

import java.text.Normalizer;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Global filters for an explicitly selected catalogue label or manually entered word. */
public final class TopicKeywords {
    public static final int BODY_LIMIT=4800;
    private static final String TOPIC_PREFIX="topic:";
    private static final Pattern WORD=Pattern.compile("[\\p{L}\\p{N}]+(?:[ .+\\-][\\p{L}\\p{N}]+)*");
    private static final Pattern SPACE=Pattern.compile("\\s+");
    private static final Pattern CANDIDATE=Pattern.compile("[a-f0-9]{64}");
    private static final Pattern CONTAINS_LETTER=Pattern.compile("\\p{L}");
    private TopicKeywords(){}

    public static String displayTerm(String value){
        String phrase=SPACE.matcher(Normalizer.normalize(value==null?"":value,Normalizer.Form.NFKC).trim()).replaceAll(" ");
        int len=phrase.codePointCount(0,phrase.length());
        if(len<2||len>24||!WORD.matcher(phrase).matches()||!CONTAINS_LETTER.matcher(phrase).find())return "";
        return phrase;
    }
    public static String key(String value){return displayTerm(value).toLowerCase(Locale.ROOT);}
    public static String topicKey(EditorialTopic topic){return TOPIC_PREFIX+topic.name();}
    static EditorialTopic editorialTopic(String key){
        return key.startsWith(TOPIC_PREFIX)?EditorialTopic.parse(key.substring(TOPIC_PREFIX.length())):null;
    }
    static String storedKey(String raw){
        if(!raw.startsWith(TOPIC_PREFIX))return key(raw);
        return editorialTopic(raw)==null?"":raw;
    }
    public static boolean validTarget(String scope,String value){
        int at=value.indexOf('@');
        if(at<=0||!CANDIDATE.matcher(value.substring(at+1)).matches())return false;
        String word=value.substring(0,at);
        if("editorial_topic".equals(scope))return word.startsWith(TOPIC_PREFIX)&&!storedKey(word).isEmpty();
        return "keyword".equals(scope)&&key(word).equals(word);
    }
    public static Set<String> active(JSONArray feedback){
        Set<String> result=new TreeSet<>();
        for(int n=0;n<feedback.length();n++){
            JSONObject row=feedback.optJSONObject(n);
            if(row==null||!"BLOCK".equals(row.optString("action")))continue;
            String target=row.optString("target");
            if(validTarget(row.optString("scope"),target))result.add(target.substring(0,target.indexOf('@')));
        }
        return result;
    }

    public static Set<String> matches(HotCandidate candidate,String body,Set<String> rules){
        if(rules.isEmpty())return Set.of();
        Set<String> hits=new TreeSet<>();
        if(!Collections.disjoint(candidate.keywordHits,rules))for(String word:candidate.keywordHits)
            if(rules.contains(word))hits.add(word);
        if(rules.stream().anyMatch(word->word.startsWith(TOPIC_PREFIX)))
            EditorialTopic.matchRequested(candidate,body,rules,hits);
        if(rules.stream().anyMatch(word->!word.startsWith(TOPIC_PREFIX))){
            String text=searchable(candidate.title+"\n"+candidate.snippet+"\n"+body);
            for(String word:rules)if(!word.startsWith(TOPIC_PREFIX)&&contains(text,word))hits.add(word);
        }
        return hits;
    }

    private static String searchable(String value){
        return Normalizer.normalize(value,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }
    private static boolean asciiWord(char ch){return ch>='a'&&ch<='z'||ch>='0'&&ch<='9';}
    /** CJK terms can share a sentence without spaces; Latin words need boundaries. */
    private static boolean contains(String text,String phrase){
        for(int at=text.indexOf(phrase);at>=0;at=text.indexOf(phrase,at+1)){
            int end=at+phrase.length();
            if((at==0||!asciiWord(phrase.charAt(0))||!asciiWord(text.charAt(at-1)))
                    &&(end==text.length()||!asciiWord(phrase.charAt(phrase.length()-1))||!asciiWord(text.charAt(end))))return true;
        }
        return false;
    }
}

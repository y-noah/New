package app.New.discovery;

import java.util.regex.*;

/** Recognizes whole generic question suffixes in release headlines. */
final class EventQuestionFrame {
    private static final String GENERIC="(?:有哪些亮点值得关注|你看好其市场前景吗)[？?]";
    private static final Pattern TAIL=Pattern.compile("[，,]\\s*"+GENERIC+"(?:\\s*"+GENERIC+")*\\s*$");
    private EventQuestionFrame(){}
    /** Whole generic questions only. Never cut at an arbitrary question mark,
     * comma or keyword; unknown and fact-bearing suffixes stay intact. */
    static String withoutGenericTail(String original){
        Matcher tail=TAIL.matcher(original);
        if(!tail.find())return original;
        String result=original.substring(0,tail.start()).stripTrailing();
        return result.isBlank()?original:result;
    }
}

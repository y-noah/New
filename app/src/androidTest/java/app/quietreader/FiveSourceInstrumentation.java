package app.quietreader;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Current source migration smoke runner, using an isolated SQLite fixture. */
public final class FiveSourceInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}

    @Override public void onStart(){
        StringBuilder report=new StringBuilder();
        int[] counts={0,0};
        File output=new File(getTargetContext().getExternalFilesDir(null),"source-migration-qa/run-"+System.currentTimeMillis());
        try{
            SourceExpansionProbe.run(this,(passed,label)->{
                counts[0]++;
                if(!passed)counts[1]++;
                report.append(passed?"PASS ":"FAIL ").append(label).append('\n');
            });
        }catch(Throwable error){
            counts[1]++;
            report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');
        }
        report.append("checks=").append(counts[0]).append(" failures=").append(counts[1]).append('\n');
        try{
            if(!output.mkdirs())throw new java.io.IOException("Could not create isolated report directory");
            try(FileOutputStream out=new FileOutputStream(new File(output,"report.txt"))){
                out.write(report.toString().getBytes(StandardCharsets.UTF_8));
            }
        }catch(java.io.IOException error){
            counts[1]++;
            report.append("ERROR ").append(error.getMessage()).append('\n');
        }
        Bundle result=new Bundle();
        result.putString("stream",report+"Output: "+output);
        finish(counts[1]==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}

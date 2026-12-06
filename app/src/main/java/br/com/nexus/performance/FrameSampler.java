package br.com.nexus.performance;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** SurfaceFlinger --latency columns: desired present, actual present, ready. */
public final class FrameSampler {
    private long previousTimestamp=0, previousSample=0;
    public void reset(){previousTimestamp=0;previousSample=0;}
    public static boolean validPackage(String s){return s!=null&&s.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");}
    public static String quote(String s){return "'"+s.replace("'","'\"'\"'")+"'";}
    public static List<String> layers(String list,String pkg){
        List<String> blast=new ArrayList<>(),normal=new ArrayList<>();
        if(!validPackage(pkg))return blast;
        for(String raw:list.split("\\r?\\n")){
            String l=raw.trim();
            if(!l.contains("SurfaceView")||!(l.contains(pkg+"/")||l.contains(pkg+"]")||l.contains(pkg+" ")))continue;
            String low=l.toLowerCase(java.util.Locale.ROOT);
            if(low.contains("background")||low.contains("bounds")||low.contains("snapshot"))continue;
            if(l.contains("BLAST"))blast.add(l);else normal.add(l);
        }
        return blast.isEmpty()?normal:blast;
    }
    public static final class Reading {
        public final Double fps;
        public final String status;
        Reading(Double f,String s){fps=f;status=s;}
    }
    public Reading sample(String output,long nowNs){
        TreeSet<Long> timestamps=new TreeSet<>();
        for(String line:output.split("\\r?\\n")){
            String[] cols=line.trim().split("\\s+");
            if(cols.length!=3)continue;
            try{
                long desired=Long.parseLong(cols[0]),actual=Long.parseLong(cols[1]),ready=Long.parseLong(cols[2]);
                if(desired>0&&actual>0&&actual<Long.MAX_VALUE&&ready>=0&&actual<=nowNs+1000000000L)timestamps.add(actual);
            }catch(NumberFormatException ignored){}
        }
        if(timestamps.isEmpty()){reset();return new Reading(null,"Sem dados da superfície");}
        long last=timestamps.last(),old=previousTimestamp,oldSample=previousSample;
        previousTimestamp=last;previousSample=nowNs;
        if(old==0||last<old||nowNs<=oldSample||nowNs-oldSample>3000000000L)return new Reading(null,"Coletando quadros");
        if(last==old)return new Reading(null,"Sem quadros novos");
        // If the ring buffer no longer contains the prior frame, samples were lost.
        if(!timestamps.contains(old))return new Reading(null,"Amostra incompleta");
        int count=timestamps.tailSet(old,false).size();
        double fps=count*1e9/(nowNs-oldSample);
        if(fps<0||fps>300)return new Reading(null,"Amostra inválida");
        return new Reading(fps,"FPS apresentado (estimado)");
    }
}

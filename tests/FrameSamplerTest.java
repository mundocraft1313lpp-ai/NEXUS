package br.com.nexus.performance;
public final class FrameSamplerTest {
    static int tests=0;
    static void check(boolean b){tests++;if(!b)throw new AssertionError("Test "+tests);}
    static String frames(int start,int end){StringBuilder b=new StringBuilder("16666667\n");for(int i=start;i<=end;i++){long t=10000000000L+i*16666667L;b.append(t).append(' ').append(t).append(' ').append(t).append('\n');}return b.toString();}
    public static void main(String[] args){
        check(FrameSampler.validPackage("com.game.test"));
        check(!FrameSampler.validPackage("com.game;id"));
        check(FrameSampler.quote("x'y").equals("'x'\"'\"'y'"));
        check(FrameSampler.layers("SurfaceView[com.game.test/A](BLAST)#1\nSurfaceView[com.game.test/A]#2\nSurfaceView[com.game.test.extra/A](BLAST)#3\nBackground for SurfaceView[com.game.test/A](BLAST)#4","com.game.test").size()==1);
        FrameSampler s=new FrameSampler();
        check(s.sample(frames(0,60),11010000000L).fps==null);
        FrameSampler.Reading r=s.sample(frames(0,120),12010000000L);
        check(r.fps!=null&&Math.abs(r.fps-60)<0.01);
        check(s.sample(frames(0,120),13010000000L).fps==null);
        s.reset();
        check(s.sample("16666667\n0 0 0\n1 9223372036854775807 1\n",14000000000L).fps==null);
        check(s.sample(frames(60,100),14000000000L).fps==null);
        check(s.sample(frames(101,120),15000000000L).fps==null);
        System.out.println(tests+" testes FrameSampler aprovados");
    }
}

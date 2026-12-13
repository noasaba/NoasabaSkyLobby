package net.noasaba.skyblock;
import java.util.*;
import java.time.*;
class PrivateTest {
    static class Time extends Clock {
        long ms=0;
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId z){return this;}
        public Instant instant(){return Instant.ofEpochMilli(ms);}
    }
    public static void main(String[] args) {
        var t=new Time();
        var q=new Invitations(t);
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
        assert !q.offer(a,a);
        assert q.offer(a,b);
        assert !q.offer(a,b);
        assert !q.consume(a,c) && !q.consume(c,b) && !q.consume(b,a);
        assert q.offer(c,b);
        t.ms=599999;
        assert q.pending(a,b) && q.consume(a,b) && !q.consume(a,b);
        assert q.pending(c,b);
        t.ms=600000;
        assert !q.pending(c,b) && !q.consume(c,b);
        assert q.offer(c,b) && !new Invitations(t).pending(c,b);
        System.out.println("PASS invite owner, recipient, self, replay, expiry, duplicates, restart");
        var sites=new HashSet<String>();
        for(int n=0;n<10;n++)sites.add(n*1600+",0");
        for(int i=11;i<=1010;i++){
            int x=Invitations.x(i),z=Invitations.z(i);
            assert x%1600==0 && z%1600==0 && z>0;
            assert sites.add(x+","+z);
        }
        assert sites.size()==1010;
        System.out.println("PASS 10 shared and 1000 personal positions distinct");
    }
}

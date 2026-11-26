package dev.veinminer.modern;
import java.util.*;
public class FrontierTest {
    static void check(boolean ok) { if(!ok) throw new AssertionError(); }
    static List<Integer> neighbors(Integer x) { return List.of(x-1,x+1); }
    static Set<Integer> run(int max, Set<Integer> mineable) {
        var f=new Frontier<>(0,max,FrontierTest::neighbors,x->Math.abs(x)<=3);
        Set<Integer> result=new HashSet<>();
        while(!f.done()) { Integer p=f.next(); if(p!=null && mineable.contains(p)) { check(result.add(p)); f.success(p); } }
        return result;
    }
    public static void main(String[] args) {
        check(run(1,Set.of(1,2)).isEmpty());
        check(run(3,Set.of(-1,1,2,3)).size()==2);
        check(run(20,Set.of(1,2,3,4)).equals(Set.of(1,2,3)));
        check(run(20,Set.of(2,3)).isEmpty());
        check(run(20,Set.of(-1,-2,1,2)).equals(Set.of(-1,-2,1,2)));
        System.out.println("5 frontier checks passed");
    }
}

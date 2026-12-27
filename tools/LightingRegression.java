package com.bruno.smash;
import java.nio.*;
import java.nio.file.*;
import java.util.Arrays;

/** Material regression and binary export for the EGL scene test. */
public class LightingRegression {
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static void put(Path dest,String name,float[] data)throws Exception{
        ByteBuffer b=ByteBuffer.allocate(data.length*4).order(ByteOrder.LITTLE_ENDIAN);
        b.asFloatBuffer().put(data);Files.write(dest.resolve(name+".bin"),b.array());
    }
    public static void main(String[] args)throws Exception{
        byte[] map=ArenaLighting.surfaceMap();
        check(map.length==128*128*4 && Arrays.equals(map,ArenaLighting.surfaceMap()),"mapa procedural determinístico");
        for(int c=0;c<4;c++){
            int min=255,max=0;
            for(int i=c;i<map.length;i+=4){min=Math.min(min,map[i]&255);max=Math.max(max,map[i]&255);}
            check(max-min>35,"canal "+c+" varia");
        }
        if(args.length>0){
            Path dest=Path.of(args[0]);Files.createDirectories(dest);
            Files.write(dest.resolve("material.rgba"),map);
            put(dest,"arena",ArenaModels.arena());
            put(dest,"projectile",ArenaModels.projectile());
            for(int i=0;i<4;i++){
                put(dest,"obstacle"+i,ArenaModels.obstacle(i));
                put(dest,"hammer"+i,ArenaModels.hammer(i));
                put(dest,"mine"+i,ArenaModels.mine(i));
                for(int j=0;j<4;j++)put(dest,"robot"+i+"_"+j,ArenaModels.robot(i,j));
            }
            put(dest,"pickup0",ArenaModels.powerup(0));put(dest,"pickup1",ArenaModels.powerup(1));
        }
        System.out.println("OK - mapa de normais, microtextura e rugosidade determinísticos");
    }
}

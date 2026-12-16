
package com.heladeradragon.hdsclassicmediaplayer;
import java.io.*;
import java.util.*;
import com.heladeradragon.hdsclassicmediaplayer.a13.A13Palette;
class MeasureFilm {
  public static void main(String[] args) throws Exception {
    int seed=(int)Long.parseLong(args[0],16), w=Integer.parseInt(args[1]), h=Integer.parseInt(args[2]);
    A13Palette a=A13Palette.from(Collections.singletonMap(seed,100), Collections.singletonList(seed));
    int[] p=new int[w*h];
    try (DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(args[3])))) {
      for(int i=0;i<p.length;i++){
        int r=in.readUnsignedByte(),g=in.readUnsignedByte(),b=in.readUnsignedByte();
        p[i]=0xff000000 | r<<16 | g<<8 | b;
      }
    }
    int film=FilmMath.filmColor(a.scrimEnd);

    float opacity=FilmMath.opacity(p,w,h);
    System.out.printf(Locale.ROOT,"%08x %08x %08x %.8f%n",film,a.playBg,a.textPrimary,opacity);
  }
}

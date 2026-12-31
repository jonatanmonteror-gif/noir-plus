import com.noirplus.tv.data.SoundShape;
/** javac -d /tmp/s app/src/main/java/com/noirplus/tv/data/SoundShape.java tools/prueba-sonido/Prueba.java && java -cp /tmp/s Prueba */
public class Prueba {
    static double db(short[] b, int ch, int c, int a, int z) { double s = 0; for (int i = a; i < z; i++) { double v = b[i * ch + c] / 32768.0; s += v * v; } return 10 * Math.log10(s / (z - a) + 1e-12); }
    public static void main(String[] x) {
        int fs = 48000, n = fs * 9; java.util.Random r = new java.util.Random(1);
        for (int ch : new int[]{1, 2, 6}) for (int mode = 0; mode < 3; mode++) {
            short[] b = new short[n * ch]; double lp = 0;
            for (int i = 0; i < n; i++) {
                double t = i / (double) fs; int seg = i / (fs * 3); // 0-3 s voz baja, 3-6 s explosión, 6-9 s voz baja
                double v = seg == 1 ? 0 : 0.045 * (Math.sin(6.283 * 220 * t) + 0.6 * Math.sin(6.283 * 1200 * t) + 0.4 * Math.sin(6.283 * 2800 * t));
                lp += 0.03 * (r.nextGaussian() - lp); double e = seg == 1 ? Math.max(-1, Math.min(1, lp * 5)) : 0;
                for (int c = 0; c < ch; c++) { double s = ch == 6 ? (c == 2 ? v + e * 0.3 : e) : v + e; b[i * ch + c] = (short) (Math.max(-1, Math.min(1, s)) * 32767); }
            }
            long t0 = System.nanoTime(); SoundShape s = new SoundShape(fs, ch); short[] part = new short[1024 * ch];
            for (int i = 0; i + 1024 <= n; i += 1024) { System.arraycopy(b, i * ch, part, 0, part.length); s.process(part, 1024, mode); System.arraycopy(part, 0, b, i * ch, part.length); }
            double ms = (System.nanoTime() - t0) / 1e6; int vc = ch == 6 ? 2 : 0; int clip = 0; for (short q : b) if (q >= 32767 || q <= -32768) clip++;
            double voz = db(b, ch, vc, fs, fs * 3), golpe = db(b, ch, 0, fs * 4, fs * 6), voz2 = db(b, ch, vc, fs * 7 + fs / 2, fs * 9 - 2000);
            System.out.printf("%d canales modo %d: voz %.1f dB, golpe %.1f dB, diferencia %.1f, voz después %.1f, topes %d, %.0f ms para 9 s%n", ch, mode, voz, golpe, golpe - voz, voz2, clip, ms);
        }
    }
}

package com.noirplus.tv.data;

/**
 * Trata el sonido ya descodificado (16 bits) para que se entiendan mejor las voces.
 * Está en Java, sin nada de Android, para poder probarlo por separado (tools/prueba-sonido).
 */
public final class SoundShape {
    public static final int NORMAL = 0, VOICE = 1, NIGHT = 2;

    private final int ch;
    // Filtros de la voz: quita retumbe por debajo de 150 Hz y realza hacia los 2,8 kHz, donde se entienden las palabras
    private final double[] shelf, peak;
    private final double[] zs = new double[2], zp = new double[2];
    private final double attack, release, limRelease;
    private double env = 0, gain = 1, target = 1, lim = 1;
    private int tick = 0;
    private static final int STEP = 32;

    public SoundShape(int sampleRate, int channels) {
        ch = channels;
        shelf = lowShelf(sampleRate, 150, -4);
        peak = peaking(sampleRate, 2800, 0.7, 4);
        attack = 1 - Math.exp(-1.0 / (0.005 * sampleRate));
        release = 1 - Math.exp(-1.0 / (0.30 * sampleRate));
        limRelease = 1 - Math.exp(-1.0 / (0.08 * sampleRate));
    }

    private static double[] peaking(double fs, double f, double q, double db) {
        double a = Math.pow(10, db / 40), w = 2 * Math.PI * f / fs, al = Math.sin(w) / (2 * q), c = Math.cos(w), a0 = 1 + al / a;
        return new double[]{(1 + al * a) / a0, -2 * c / a0, (1 - al * a) / a0, -2 * c / a0, (1 - al / a) / a0};
    }

    private static double[] lowShelf(double fs, double f, double db) {
        double a = Math.pow(10, db / 40), w = 2 * Math.PI * f / fs, c = Math.cos(w), al = Math.sin(w) / 2 * Math.sqrt(2), s = 2 * Math.sqrt(a) * al;
        double a0 = (a + 1) + (a - 1) * c + s;
        return new double[]{a * ((a + 1) - (a - 1) * c + s) / a0, 2 * a * ((a - 1) - (a + 1) * c) / a0, a * ((a + 1) - (a - 1) * c - s) / a0,
            -2 * ((a - 1) + (a + 1) * c) / a0, ((a + 1) + (a - 1) * c - s) / a0};
    }

    private static double run(double[] k, double[] z, double x) {
        double y = k[0] * x + z[0];
        z[0] = k[1] * x - k[3] * y + z[1];
        z[1] = k[2] * x - k[4] * y;
        return y;
    }

    private double voice(double x) { return run(peak, zp, run(shelf, zs, x)); }

    /** Cuánto se sube o se baja según lo fuerte que suene (modo noche): lo flojo sube, los golpes bajan. */
    private static double nightGain(double power) {
        double db = 10 * Math.log10(power + 1e-12);
        double makeup = db < -62 ? 0 : db < -50 ? 9 * (db + 62) / 12 : 9; // el silencio no se sube: solo se oiría el soplido
        double cut = db > -32 ? (db + 32) * (1 - 1 / 3.5) : 0;
        return Math.pow(10, (makeup - cut) / 20);
    }

    private double[] f = new double[16];

    /** [buf]: muestras intercaladas. Se cambian en el sitio. */
    public void process(short[] buf, int frames, int mode) {
        if (mode == NORMAL) return;
        for (int i = 0; i < frames; i++) {
            int o = i * ch;
            for (int c = 0; c < ch; c++) f[c] = buf[o + c] / 32768.0;
            if (ch >= 3 && ch != 4) {
                // 5.1 y 7.1: las voces van en el canal del centro
                for (int c = 0; c < ch; c++) f[c] = c == 2 ? voice(f[c]) * 1.6 : f[c] * 0.72;
            } else if (ch == 2) {
                double m = voice((f[0] + f[1]) / 2) * 1.2, s = (f[0] - f[1]) / 2 * 0.75;
                f[0] = m + s; f[1] = m - s;
            } else if (ch == 1) f[0] = voice(f[0]) * 1.1;
            if (mode == NIGHT) {
                double p = 0;
                for (int c = 0; c < ch; c++) p = Math.max(p, f[c] * f[c]);
                env += (p > env ? attack : release) * (p - env);
                if (tick++ % STEP == 0) target = nightGain(env);
                gain += (target - gain) / STEP;
                for (int c = 0; c < ch; c++) f[c] *= gain;
            }
            double top = 0;
            for (int c = 0; c < ch; c++) top = Math.max(top, Math.abs(f[c]));
            double want = top > 0.96 ? 0.96 / top : 1;
            lim = want < lim ? want : lim + (want - lim) * limRelease;
            for (int c = 0; c < ch; c++) buf[o + c] = (short) Math.max(-32768, Math.min(32767, Math.round(f[c] * lim * 32767)));
        }
    }
}

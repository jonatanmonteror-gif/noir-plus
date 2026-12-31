package com.noirplus.tv.data;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Cuánto cuenta cada cosa que ves para las recomendaciones. Son solo cuentas (en Java y sin nada de Android) para
 * poder probarlas aparte: tools/prueba-gustos. Este archivo es el mismo en Android y en Windows.
 */
public final class Taste {
    private Taste() {}

    public static final long MIN_SHOW = 5 * 60_000L;

    /** Lo visto de verdad de una serie o de una película (sin contar lo que se adelanta). */
    public static final class Rec {
        public long ms;      // tiempo visto en total
        public long time;    // última vez
        public boolean film; // película terminada
        public boolean season; // temporada terminada
        public final LinkedHashSet<String> done = new LinkedHashSet<>(); // capítulos terminados
        public final LinkedHashMap<String, Long> part = new LinkedHashMap<>(); // tiempo visto de cada capítulo a medias
    }

    /** Lo avanzado viendo entre dos miradas al reloj; 0 si se ha saltado. */
    public static long played(long lastPos, long pos, long elapsed) {
        long d = pos - lastPos;
        return d > 0 && d <= elapsed * 3 + 1500 ? d : 0;
    }

    /** Suma un trozo visto. [before]: por dónde iba si ya estaba a medias antes de empezar a contar. Devuelve si con esto se termina. */
    public static boolean add(Map<String, Rec> all, String title, String ep, long played, long pos, long dur, boolean lastOfSeason, long before, long now) {
        Rec r = all.remove(title);
        if (r == null) { r = new Rec(); if (before > 0) { r.ms = before; r.part.put(ep, before); } }
        all.put(title, r); // al final: lo más reciente
        r.ms += played; r.time = now;
        boolean movie = title.equals(ep);
        if (movie ? r.film : r.done.contains(ep)) return false;
        long p = (r.part.containsKey(ep) ? r.part.remove(ep) : 0) + played;
        r.part.put(ep, p);
        while (r.part.size() > 12) r.part.remove(r.part.keySet().iterator().next());
        if (dur <= 0 || pos < dur * 0.9 || p < dur * (movie ? 0.7 : 0.6)) return false;
        r.part.remove(ep);
        if (movie) r.film = true; else { r.done.add(ep); if (lastOfSeason && r.done.size() >= 3) r.season = true; }
        return true;
    }

    /** Lo que pesa haberlo visto: un rato, nada; un capítulo, muy poco; tres, bastante; temporada o película entera, mucho. */
    public static double viewed(Rec r) {
        if (r == null) return 0;
        int n = r.done.size();
        if (r.film || r.season || n >= 8) return 5;
        return n >= 3 ? 3 : n == 2 ? 1 : n == 1 ? 0.5 : 0;
    }

    /** Lo de hace un año vale la mitad (y nunca menos de un cuarto). */
    public static double fresh(long time, long now) {
        return time <= 0 ? 1 : Math.max(0.25, Math.pow(0.5, Math.max(0, now - time) / (365.0 * 86_400_000)));
    }

    /** Peso final. [old]: lo que pesa por lo terminado antes de llevar esta cuenta. [stars]: tu nota (0 = sin nota). Negativo = no te gustó. */
    public static double weight(Rec r, double old, boolean fav, double stars, long ratedAt, long now) {
        double w = Math.max(viewed(r) * fresh(r == null ? 0 : r.time, now), old);
        if (stars >= 4) return 8 * fresh(ratedAt, now);
        if (stars > 0 && stars <= 2) return -6 * fresh(ratedAt, now);
        if (stars > 0) w *= 0.6; // ni fu ni fa
        return fav ? Math.max(w, 1.5) : w;
    }

    /** ¿Sale en «Continuar viendo»? Con menos de 5 minutos vistos de verdad, no (salvo que ya sigas la serie). */
    public static boolean shows(Rec r, long savedAt, long pos, long dur) {
        // Sin cuenta propia, o guardado después desde otro aparato: vale por dónde va
        if (r == null || savedAt > r.time + 60_000) return dur <= 0 || pos >= MIN_SHOW;
        return r.ms >= MIN_SHOW || !r.done.isEmpty();
    }

    /** Afinidad con tus géneros, de -1 a 1: la media, para que no gane lo que lleva muchas etiquetas. */
    public static double genres(Collection<Integer> genres, Map<Integer, Double> mine) {
        if (genres == null || genres.isEmpty() || mine.isEmpty()) return 0;
        double top = 0, s = 0;
        for (double v : mine.values()) top = Math.max(top, Math.abs(v));
        for (int g : genres) { Double v = mine.get(g); if (v != null) s += v; }
        return top == 0 ? 0 : s / genres.size() / top;
    }

    /** Nota de un candidato. [similar]: parecido a lo que te gustó (-1 a 1). [people]: gente que te gusta (0 a 1). [rating]: nota media sobre 10. */
    public static double score(double genres, double similar, double people, double rating) {
        return 4 * genres + 6 * similar + 2 * people + 0.08 * Math.max(0, Math.min(10, rating));
    }

    // ---------- Guardar y leer ----------
    public static String write(Map<String, Rec> all) {
        List<Map.Entry<String, Rec>> l = new ArrayList<>(all.entrySet());
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Rec> e : l.subList(Math.max(0, l.size() - 400), l.size())) {
            Rec r = e.getValue();
            b.append(e.getKey()).append('\t').append(r.ms).append('\t').append(r.time).append('\t').append(r.film ? "f" : "").append(r.season ? "s" : "").append('\t')
                .append(String.join(",", r.done)).append('\t');
            boolean first = true;
            for (Map.Entry<String, Long> p : r.part.entrySet()) { if (!first) b.append(','); first = false; b.append(p.getKey()).append('=').append(p.getValue()); }
            b.append('\n');
        }
        return b.toString();
    }

    public static LinkedHashMap<String, Rec> read(String text) {
        LinkedHashMap<String, Rec> all = new LinkedHashMap<>();
        for (String line : (text == null ? "" : text).split("\n")) {
            String[] c = line.split("\t", -1);
            if (c.length < 6) continue;
            try {
                Rec r = new Rec();
                r.ms = Long.parseLong(c[1]); r.time = Long.parseLong(c[2]); r.film = c[3].contains("f"); r.season = c[3].contains("s");
                for (String d : c[4].split(",")) if (!d.isEmpty()) r.done.add(d);
                for (String p : c[5].split(",")) { int i = p.lastIndexOf('='); if (i > 0) r.part.put(p.substring(0, i), Long.parseLong(p.substring(i + 1))); }
                all.put(c[0], r);
            } catch (NumberFormatException ignored) { }
        }
        return all;
    }
}

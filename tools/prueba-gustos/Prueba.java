import com.noirplus.tv.data.Taste;
import java.util.*;
/** javac -d /tmp/g app/src/main/java/com/noirplus/tv/data/Taste.java tools/prueba-gustos/Prueba.java && java -cp /tmp/g Prueba */
public class Prueba {
    static int bad = 0; static long now = 1_800_000_000_000L; static final long MIN = 60_000, DAY = 86_400_000;
    static void ok(String n, boolean v) { System.out.println((v ? "BIEN " : "MAL  ") + n); if (!v) bad++; }
    /** Ve de verdad desde [from] hasta [to] minutos, mirando cada segundo. */
    static void see(Map<String, Taste.Rec> a, String t, String e, double from, double to, double dur, boolean last, long before) {
        for (long p = (long) (from * MIN); p < to * MIN; p += 1000) { now += 1000; Taste.add(a, t, e, Taste.played(p, p + 1000, 1000), p + 1000, (long) (dur * MIN), last, before, now); }
    }
    static double w(Map<String, Taste.Rec> a, String t) { return Taste.weight(a.get(t), 0, false, 0, 0, now); }
    public static void main(String[] x) {
        Map<String, Taste.Rec> a = new LinkedHashMap<>();
        see(a, "S1", "e1", 0, 10, 45, false, 0); ok("10 minutos de una serie no cuentan", w(a, "S1") == 0);
        ok("pero si salen en Continuar viendo", Taste.shows(a.get("S1"), now, 10 * MIN, 45 * MIN));
        see(a, "S1", "e1", 10, 44, 45, false, 0); ok("un capitulo, muy poco", Math.abs(w(a, "S1") - 0.5) < .01);
        see(a, "S1", "e2", 1, 43, 45, false, 0); see(a, "S1", "e3", 1, 43, 45, false, 0); ok("tres capitulos, bastante", Math.abs(w(a, "S1") - 3) < .01);
        see(a, "S1", "e4", 0, 2, 45, false, 0); ok("2 minutos del siguiente: la serie sigue en Continuar viendo", Taste.shows(a.get("S1"), now, 2 * MIN, 45 * MIN));
        see(a, "S2", "a", 0, 44, 45, false, 0); see(a, "S2", "b", 0, 44, 45, false, 0); see(a, "S2", "c", 0, 44, 45, true, 0); ok("temporada terminada, mucho", Math.abs(w(a, "S2") - 5) < .01);
        see(a, "M1", "M1", 0, 3, 100, false, 0); ok("3 minutos de una peli: fuera de Continuar viendo", !Taste.shows(a.get("M1"), now, 3 * MIN, 100 * MIN));
        Taste.add(a, "M1", "M1", Taste.played(3 * MIN, 95 * MIN, 1000), 95 * MIN, 100 * MIN, false, 0, now); see(a, "M1", "M1", 95, 100, 100, false, 0);
        ok("adelantar hasta el final no la da por vista", w(a, "M1") == 0); ok("y adelantar no suma tiempo", a.get("M1").ms <= 8 * MIN + 1000);
        see(a, "M2", "M2", 0, 95, 100, false, 0); ok("peli entera, mucho", Math.abs(w(a, "M2") - 5) < .01);
        see(a, "M3", "M3", 50, 95, 100, false, 50 * MIN); ok("peli empezada antes de llevar la cuenta y terminada ahora", Math.abs(w(a, "M3") - 5) < .01);
        ok("a 1,5x cuenta igual", Taste.played(0, 1500, 1000) == 1500); ok("un salto de 10 s no", Taste.played(0, 11000, 1000) == 0); ok("hacia atras no", Taste.played(5000, 1000, 1000) == 0);
        ok("terminada con 1 estrella, resta", Taste.weight(a.get("M2"), 0, false, 1, now, now) < 0); ok("5 estrellas es lo que mas", Taste.weight(null, 0, false, 5, now, now) > 5);
        ok("Mi lista, un poco", Taste.weight(null, 0, true, 0, 0, now) == 1.5); ok("hace un año, la mitad", Math.abs(Taste.weight(a.get("M2"), 0, false, 0, 0, a.get("M2").time + 365 * DAY) - 2.5) < .01);
        ok("sin cuenta propia: por donde va", !Taste.shows(null, now, 4 * MIN, 45 * MIN) && Taste.shows(null, now, 6 * MIN, 45 * MIN) && Taste.shows(null, now, 0, 0));
        Map<Integer, Double> g = new HashMap<>(); g.put(18, 10.0); g.put(35, 2.0); g.put(27, -6.0);
        ok("un genero claro gana a muchas etiquetas", Taste.genres(List.of(18), g) > Taste.genres(List.of(18, 35, 99, 12), g)); ok("lo que no te gusta baja", Taste.genres(List.of(27), g) < 0);
        ok("parecido a varias que te gustaron gana a solo el genero", Taste.score(.5, .8, 0, 6) > Taste.score(1, 0, 0, 9));
        ok("se guarda y se lee igual", Taste.write(Taste.read(Taste.write(a))).equals(Taste.write(a))); ok("un archivo roto no rompe nada", Taste.read("x\ty\nzz\t1\t2\t\t\t\n").size() == 1);
        System.out.println("FALLOS " + bad); System.exit(bad);
    }
}

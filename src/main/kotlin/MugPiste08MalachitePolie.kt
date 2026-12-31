/*
 * MugPiste08MalachitePolie.kt — piste 8 bis · Malachite polie (version M2 calmée, retenue le 29 décembre 2026).
 *
 * Remplace, pour la boutique, la malachite d'origine (PisteMalachite, jugée trop chargée) : des bandes larges et
 * calmes, comme une malachite polie en cabochon, d'après les photos fournies par Laetitia. Conception de Claude
 * (esquisse Python « M2 », puis portage ici) ; ce n'est pas un portage de esquisses_reference.py.
 *
 * 1. Deux systèmes de bandes centrés hors de l'image, en (250 ; −1100) et (2650 ; 2300), coordonnées déformées
 *    par trois bruits lents (2;1000 et 8;1200, amplitude 380 ; 9;420, amplitude 14). Ils se rencontrent sur une
 *    diagonale soulignée d'un filet sombre de 6 px.
 * 2. Suite de bandes (graine 12) : bandes de 14 à 70 px dont le niveau suit une marche lente (alternance douce),
 *    léger dégradé dans chaque bande, fines stries ; rares filets clairs et sombres.
 * 3. « Calmée » : un filet clair sur deux prend le ton de la bande précédente (mêmes tirages, donc mêmes bandes),
 *    et le filet de la jonction s'efface sous le médaillon du dos.
 * 4. Lissage de 1 px de rendu, puis médaillons à filet ocre de 3 px.
 *
 * Toutes les couleurs sont dans PaletteMalachitePolie (version lapis-lazuli : changer la palette seule).
 */

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow

data class PaletteMalachitePolie(
    /** Tons de la pierre, du plus sombre au plus clair (rampe régulière). */
    val tons: List<String> = listOf("#021208", "#04240D", "#063A1F", "#0A5532", "#0B6E45", "#0E8A5A", "#2AA978", "#6FCFA6"),
    val filetMedaillon: String = RepereMug.OC,
    val medaillon: String = "#052019",
    val anneauColombe: String = RepereMug.OC,
    val contour: String = "#041712"
)

class PisteMalachitePolie(
    val graine: Long = 12,
    /** Un filet clair sur `garderClairs` est conservé (1 = tous). */
    val garderClairs: Int = 2,
    val palette: PaletteMalachitePolie = PaletteMalachitePolie()
) : PisteMug("8 bis · Malachite polie", "08_malachite_polie", palette.contour, 6.0) {

    private class Bande(val type: String, val largeur: Double, val t0: Double = 0.0, val t1: Double = 0.0,
                        val periode: Double = 0.0, val gamma: Double = 0.0)

    private val centre1 = doubleArrayOf(250.0, -1100.0)
    private val centre2 = doubleArrayOf(2650.0, 2300.0)
    private val decalage2 = 520.0

    /** Teinte de la rampe des tons pour t (0 à 1, borné), interpolation sRGB. */
    private fun ton(t: Double): Rgb {
        val n = palette.tons.size - 1
        val x = t.coerceIn(0.0, 1.0) * n
        val i = minOf(x.toInt(), n - 1)
        return Rgb.mix(Rgb.hex(palette.tons[i]), Rgb.hex(palette.tons[i + 1]), x - i)
    }

    override fun fond(t: ToileMug) {
        val na = BruitsMug.champ("2;1000"); val nb = BruitsMug.champ("8;1200"); val nc = BruitsMug.champ("9;420")
        val v = FloatArray(t.n); val jonction = BooleanArray(t.n)
        val S = RepereMug.S.toDouble(); val B = RepereMug.B
        ToileMug.parLignes { j ->
            val y = j / S
            for (i in 0 until RepereMug.WS) {
                val x = i / S; val k = j * RepereMug.WS + i
                val X = x + ((na.at(x, y).toFloat() - 0.5f) * 380f).toDouble()
                val Y = y + ((nb.at(x, y).toFloat() - 0.5f) * 380f).toDouble() + ((nc.at(x, y).toFloat() - 0.5f) * 14f).toDouble()
                val v1 = hypot(X - centre1[0], Y - centre1[1])
                val v2 = hypot(X - centre2[0], Y - centre2[1]) - decalage2
                v[k] = minOf(v1, v2).toFloat()
                jonction[k] = abs(v1 - v2) < 3.0 && !(hypot(x - B[0], y - B[1]) < 640.0 && y > B[1])
            }
        }
        // --- suite de bandes (mêmes tirages que l'esquisse, dans le même ordre)
        var vmin = Float.MAX_VALUE; var vmax = -Float.MAX_VALUE
        for (x in v) { if (x < vmin) vmin = x; if (x > vmax) vmax = x }
        val R = PyRandom(graine)
        val e = mutableListOf(vmin.toDouble() - 5); val spec = mutableListOf<Bande>(); var niv = 0.35
        val fin = vmax.toDouble() + 5
        while (e.last() < fin) {
            val q = R.random()
            if (q < 0.07) spec += Bande("clair", R.uniform(1.2, 2.2))
            else if (q < 0.11) spec += Bande("sombre", R.uniform(1.0, 1.8))
            else {
                val sens = R.choice(listOf(-1, 1))
                niv = minOf(0.62, maxOf(0.12, niv + sens * R.uniform(0.06, 0.2)))
                val largeur = R.uniform(14.0, 70.0); val t1 = niv + R.uniform(0.03, 0.09)
                val per = R.uniform(2.6, 5.0); val gam = R.uniform(0.8, 1.6)
                spec += Bande("bande", largeur, niv, t1, per, gam)
            }
            e.add(e.last() + spec.last().largeur)
        }
        if (garderClairs > 1) {
            var n = 0
            for (i in spec.indices) if (spec[i].type == "clair") {
                if (n % garderClairs != 0 && i > 0 && spec[i - 1].type == "bande") spec[i] = Bande("suite", spec[i].largeur, spec[i - 1].t1)
                n++
            }
        }
        // --- couleur de chaque pixel
        val clair = ton(0.97); val sombre = Rgb.hex(palette.tons[0])
        val ea = e.toDoubleArray()
        ToileMug.parLignes { j ->
            for (i in 0 until RepereMug.WS) {
                val k = j * RepereMug.WS + i; val vv = v[k].toDouble()
                // searchsorted(e, v, 'right') - 1, borné
                var lo = 0; var hi = ea.size
                while (lo < hi) { val m = (lo + hi) ushr 1; if (ea[m] <= vv) lo = m + 1 else hi = m }
                val ix = (lo - 1).coerceIn(0, spec.size - 1)
                val s = spec[ix]
                val c = when (s.type) {
                    "bande" -> {
                        val u = (vv - ea[ix]) / (ea[ix + 1] - ea[ix])
                        val stries = (0.5 + 0.5 * cos(2 * PI * (vv - ea[ix]) / s.periode)).pow(8)
                        ton(s.t0 + (s.t1 - s.t0) * u.pow(s.gamma) - 0.055 * stries)
                    }
                    "clair" -> clair
                    "suite" -> ton(s.t0)
                    else -> sombre
                }
                t.set(k, if (jonction[k]) sombre else c)
            }
        }
        val r = ToileMug.flouGaussien(t.r, 1.0); val g = ToileMug.flouGaussien(t.g, 1.0); val b = ToileMug.flouGaussien(t.b, 1.0)
        r.copyInto(t.r); g.copyInto(t.g); b.copyInto(t.b)
    }

    override fun formes(k: DessinMug) {
        for (o in listOf(RepereMug.F, RepereMug.B)) { k.disc(o, 373.0, palette.filetMedaillon); k.disc(o, 370.0, palette.medaillon) }
        k.ring(RepereMug.F, 242.0, palette.anneauColombe, 1.8)
    }
}
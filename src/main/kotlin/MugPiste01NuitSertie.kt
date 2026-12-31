/*
 * MugPiste01NuitSertie.kt — piste 1 · Nuit d'encre (30 décembre 2026) : Nuit vive redessinée, ciel « serti ».
 * Dessin nouveau de Claude (pas un portage de esquisses_reference.py), à la demande de Laetitia, qui voulait voir
 * l'effet de trois pistes d'amélioration :
 *
 * 1. Le ciel converge vers la colombe : presque vide derrière le médaillon du dos, il s'étoile progressivement
 *    jusqu'à la couronne. La densité dépend de la distance à F mesurée autour du mug (le bord droit et le bord
 *    gauche de l'image se rejoignent près de l'anse).
 * 2. Plus de taches sombres autour des médaillons : un dégradé continu, du bleu nuit (dos) au bleu de Prusse
 *    (face), avec une lueur très large autour de la colombe et une légère variation de matière, comme un émail.
 * 3. Trois niveaux d'étoiles : une poussière fine et pâle, des points nets (ivoire, blanc, quelques ocre clair),
 *    et six éclats à quatre branches au plus. Taille minimale : 1,3 px de rayon (2,6 px de diamètre à 300 ppp).
 *
 * Trois variantes ont été comparées : nuit d'encre (sans voie lactée), voile vers la couronne, voile léger.
 * Laetitia a retenu la nuit d'encre le 30 décembre 2026 ; les voiles ont été retirés du code.
 * Colombe, couronne d'étoiles de Bethléem et couleurs des étoiles : identiques à PisteNuitVive.
 */

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow

class PisteNuitSertie(
    val graine: Long = 21,
    val rayonCouronne: Double = 392.0,
    val tailleEtoileCouronne: Double = 34.0
) : PisteMug("1 · Nuit d'encre", "01_nuit_encre", "#060A22", 6.0) {

    private val nMatiere = BruitsMug.champ("3;900")

    /** Dégradé de fond : du dos (0) à la face (1). Tons choisis par Claude. */
    private val fondRampe = RampeMug(listOf(0.0 to "#03051A", 0.45 to "#060C2E", 0.75 to "#0A1540", 1.0 to "#11214F"))
    private val W = RepereMug.W.toDouble()

    /** Distance horizontale à F autour du mug (les deux bords de l'image se rejoignent). */
    private fun dxF(x: Double): Double { val d = abs(x - RepereMug.F[0]); return min(d, W - d) }
    private fun distF(x: Double, y: Double) = hypot(dxF(x), y - RepereMug.F[1])

    /** Position sur le dégradé dos → face : 0 au dos, 1 sur la colombe. */
    private fun versFace(x: Double, y: Double): Double {
        // 1 sur F, 0 à l'opposé, sans pli (cosinus) ; lueur très large et faible autour de la colombe
        val lin = 0.5 + 0.5 * cos(2 * PI * dxF(x) / W)
        val lueur = exp(-(distF(x, y) / 1100.0).pow(2))
        return (0.75 * lin + 0.25 * lueur).coerceIn(0.0, 1.0)
    }

    override fun fond(t: ToileMug) {
        val S = RepereMug.S.toDouble()
        ToileMug.parLignes { j ->
            val y = j / S
            for (i in 0 until RepereMug.WS) {
                val x = i / S; val k = j * RepereMug.WS + i
                var c = fondRampe.at(versFace(x, y))
                // matière d'émail : ±4 % de luminosité, à très grande échelle
                val m = 1 + 0.08 * (nMatiere.at(x, y) - 0.5)
                c = Rgb(c.r * m, c.g * m, c.b * m)
                var h = (i * 73856093) xor (j * 19349663); h = h xor (h ushr 13); h *= 0x5bd1e995; h = h xor (h ushr 15)
                val g = ((h and 0xFFFF) / 65535.0 - 0.5) * 0.012
                t.set(k, Rgb(c.r + g, c.g + g, c.b + g))
            }
        }
    }

    /** Densité d'étoiles (0 à 1) : presque nulle au dos, maximale autour de la couronne. */
    private fun densite(x: Double, y: Double): Double {
        val d = distF(x, y)
        return 0.04 + 0.96 * exp(-((d - 470).coerceAtLeast(0.0) / 560.0).pow(2))
    }

    /** Bande sombre autour de la couronne et zones réservées : pas d'étoile du ciel. */
    private fun libre(x: Double, y: Double, r: Double): Boolean {
        if (distF(x, y) - r < rayonCouronne + tailleEtoileCouronne + 40) return false
        return RepereMug.far(x, y, 360.0, 345.0) && y > r + 4 && y < RepereMug.H - r - 4
    }

    override fun formes(k: DessinMug) {
        val R = PyRandom(graine)
        val H = RepereMug.H.toDouble()
        val nuit = Rgb.hex("#060A22")
        val nettes = listOf(RepereMug.IV, RepereMug.IV, RepereMug.IV, "#FFFFFF", "#FFFFFF", "#DDE4F4", "#DDE4F4", RepereMug.OC2)

        // niveau 1 : poussière fine et pâle
        repeat(7000) {
            val x = R.uniform(0.0, W); val y = R.uniform(0.0, H)
            val p = R.random(); val f = R.uniform(0.35, 0.7)
            if (p > 0.32 * densite(x, y) || !libre(x, y, 2.0)) return@repeat
            k.disc(doubleArrayOf(x, y), 1.3, Rgb.mix(Rgb.hex(RepereMug.IV), nuit, f))
        }
        // niveau 2 : points nets
        repeat(2600) {
            val x = R.uniform(0.0, W); val y = R.uniform(0.0, H)
            val p = R.random(); val u = R.random(); val c = nettes[(R.random() * nettes.size).toInt()]
            if (p > 0.11 * densite(x, y) || !libre(x, y, 4.0)) return@repeat
            k.disc(doubleArrayOf(x, y), 1.8 + 1.9 * u.pow(2.5), c)
        }
        // niveau 3 : six éclats au plus, espacés, là où le ciel est dense
        val eclats = mutableListOf<DoubleArray>()
        repeat(3000) {
            if (eclats.size >= 6) return@repeat
            val x = R.uniform(0.0, W); val y = R.uniform(40.0, H - 40); val r = R.uniform(24.0, 40.0)
            val p = R.random()
            if (p > densite(x, y).pow(2) || !libre(x, y, r + 20)) return@repeat
            if (eclats.any { hypot(x - it[0], y - it[1]) < 330 }) return@repeat
            eclats += doubleArrayOf(x, y, r)
        }
        for (e in eclats) {
            val o = doubleArrayOf(e[0], e[1])
            k.spark(o, e[2], RepereMug.IV, PI / 2, 0.045)
            k.disc(o, 2.2, "#FFFFFF")
        }
        // couronne de douze étoiles de Bethléem (identique à PisteNuitVive)
        for (j in 0 until 12) {
            val o = pol(RepereMug.F, rayonCouronne, -PI / 2 + 2 * PI * j / 12)
            etoileBethleemCouronne(k, o, tailleEtoileCouronne, RepereMug.OC2)
            k.disc(o, 3.0, RepereMug.IV)
        }
    }
}

/** Étoile de la couronne : huit branches effilées (verticales 1, horizontales 0,82, diagonales 0,6 ; creux 0,1). */
fun etoileBethleemCouronne(k: DessinMug, o: DoubleArray, r: Double, couleur: String) {
    val branches = doubleArrayOf(0.82, 0.6, 1.0, 0.6, 0.82, 0.6, 1.0, 0.6)
    k.newPath()
    for (i in 0 until 8) {
        val a = PI * i / 4
        k.lineTo(pol(o, r * branches[i], a))
        k.lineTo(pol(o, r * 0.1, a + PI / 8))
    }
    k.closePath(); k.fs(couleur, 0.0)
}

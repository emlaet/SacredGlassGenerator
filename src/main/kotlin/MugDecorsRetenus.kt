/*
 * MugDecorsRetenus.kt — les trois décors « pierre » retenus par Laetitia le 31 décembre 2026 (anciennement
 * MugPiste08Finalistes.kt) :
 * 01 A Malachite sobre, 05 A Quartzite sobre, 06 B passé en indigo / bleu encre.
 *
 * Améliorations proposées par Claude et acceptées :
 *  01 A : un seul faisceau majeur (entre les deux médaillons), deux faisceaux mineurs réduits à des filets, dans les
 *         angles ; masses légèrement plus claires en leur milieu (profondeur de pierre polie, sans reflet).
 *  05 A : ivoire et taupes refroidis ; veine qui passe sous le médaillon de la colombe et encadre la face ; corps
 *         et brins un peu plus contrastés, pour résister à l'impression.
 *  06 B : Laetitia ne tient plus à l'illusion du marbre : seule compte l'élégance. Un grand ruban indigo à brins
 *         parallèles, qui s'élargit et s'affine en courbes lentes, et un ruban fin bleu ardoise. Pas d'îlots.
 */

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private fun g1(s: Double, e: Double, cle: Int) = GrainLapis.at(s, 0.5, e, cle)
private fun couv(d: Double, w: Double) = if (w <= 0) 0.0 else 1 - smoothstep(w / 2 - 0.35, w / 2 + 0.35, abs(d))

// ------------------------------------------------------------------ 01 A malachite affinée

/**
 * Variantes du 31 décembre (accord de Laetitia ; la version d'origine reste la valeur par défaut) :
 * - douce : contraste bord / milieu des masses divisé par deux environ (plus de lignes de contour parasites) ;
 * - dosCalme : le faisceau mineur du dos devient une simple continuation des masses (mêmes tirages, donc les masses
 *   ne bougent pas) et les autres faisceaux s'estompent en approchant du médaillon du dos ;
 * - joint : ligne sombre de rencontre des deux systèmes de bandes (gardée ou non, au choix de Laetitia).
 */
class PisteMalachiteFinale(val graine: Long = 21, val douce: Boolean = false, val dosCalme: Boolean = false, val joint: Boolean = true) :
    PistePierre("01 A+ · Malachite architecturale" + (if (douce) ", douce" else ", affinée") + (if (!joint) ", sans joint" else ""),
        if (!douce && !dosCalme && joint) "f01_malachite" else "f01" + (if (joint) "b" else "c") + "_malachite_douce" + (if (joint) "" else "_sans_joint"),
        "#041712", "#052019", DisqueMedaillon.UNI) {

    private val na = BruitsMug.champ("2;1000"); private val nb = BruitsMug.champ("8;1200")
    private val c1 = doubleArrayOf(250.0, -1100.0); private val c2 = doubleArrayOf(2650.0, 2300.0)
    private val inflexion = doubleArrayOf(1300.0, 200.0, 420.0, 90.0)

    /** Bande : largeur, couleur des bords, couleur du milieu (égale pour les bandes fines). */
    private class Bande(val debut: Double, val fin: Double, val bord: Rgb, val milieu: Rgb, val faisceau: Boolean = false, val fond: Rgb = bord)
    private val bandes = ArrayList<Bande>()

    private fun champ(x: Double, y: Double): DoubleArray {
        val X = x + (na.at(x, y) - 0.5) * 300; val Y = y + (nb.at(x, y) - 0.5) * 300
        val v1 = hypot(X - c1[0], Y - c1[1]); val v2 = hypot(X - c2[0], Y - c2[1]) - 520
        var v = min(v1, v2) - 900
        v += inflexion[3] * exp(-((X - inflexion[0]).pow(2) + (Y - inflexion[1]).pow(2)) / (inflexion[2] * inflexion[2]))
        return doubleArrayOf(v, v1 - v2)
    }

    init {
        // niveaux des faisceaux : le majeur passe entre les médaillons, les mineurs près des angles opposés
        val majeur = champ(1350.0, 560.0)[0]
        val mineurs = listOf(champ(2650.0, 60.0)[0], champ(80.0, 1000.0)[0])
        val R = PyRandom(graine)
        val profonds = listOf("#082D27", "#07503F", "#0A3D33")
        var v = -600.0
        fun masse(jusqua: Double) {
            while (v < jusqua - 40) {
                val l = min(R.uniform(200.0, 360.0), jusqua - v)
                val c = Rgb.hex(profonds[R.randint(0, 2)])
                bandes += Bande(v, v + l, Rgb.mix(c, Rgb.hex("#041712"), if (douce) 0.12 else 0.25), Rgb.mix(c, Rgb.hex("#08745A"), if (douce) 0.09 else 0.18))
                v += l
            }
            v = jusqua
        }
        fun faisceau(fins: List<Pair<Double, String>>, efface: Boolean) {
            val fond = bandes.last().bord
            for ((l, c) in fins) {
                bandes += if (efface) Bande(v, v + l, fond, fond) else Bande(v, v + l, Rgb.hex(c), Rgb.hex(c), true, fond)
                v += l
            }
        }
        val niveaux = (listOf(majeur) + mineurs).sorted()
        for (n in niveaux) {
            masse(n - 40)
            if (n == majeur) faisceau(listOf(12.0 to "#08745A", 6.0 to "#082D27", 18.0 to "#368B70", 5.0 to "#082D27", 8.0 to "#2A7F65", 7.0 to "#07503F", 3.0 to "#82AA98"), false)
            else faisceau(listOf(4.0 to "#08745A", 9.0 to "#082D27", 3.0 to "#368B70"), dosCalme && n == mineurs[1])
        }
        masse(3200.0)
    }

    private fun couleur(v: Double, visibilite: Double = 1.0): Rgb {
        var lo = 0; var hi = bandes.size - 1
        while (hi > lo) { val m = (lo + hi) / 2; if (bandes[m].fin <= v) lo = m + 1 else hi = m }
        val b = bandes[lo.coerceIn(0, bandes.size - 1)]
        val p = ((v - b.debut) / (b.fin - b.debut)).coerceIn(0.0, 1.0)
        val c = Rgb.mix(b.bord, b.milieu, (4 * p * (1 - p)).pow(0.7))
        return if (b.faisceau && visibilite < 1) Rgb.mix(b.fond, c, visibilite) else c
    }

    override fun pierre(t: ToileMug) {
        val joint = Rgb.hex("#041712")
        peindreMug(t, 0.004) { x, y, w ->
            val f = champ(x, y); val g = (abs(champ(x + w, y)[0] - f[0]) + abs(champ(x, y + w)[0] - f[0])).coerceIn(0.05, 4.0)
            // dos calme : les faisceaux s'estompent (jusqu'à 35 % de leur contraste) près du médaillon du dos
            val vis = if (!dosCalme) 1.0 else {
                val dx = abs(x - RepereMug.B[0]).let { min(it, RepereMug.W - it) }
                0.35 + 0.65 * smoothstep(350.0, 950.0, hypot(dx, (y - RepereMug.B[1]) * 0.6))
            }
            val a = couleur(f[0] - g / 3, vis); val b = couleur(f[0], vis); val c = couleur(f[0] + g / 3, vis)
            var r = Rgb((a.r + b.r + c.r) / 3, (a.g + b.g + c.g) / 3, (a.b + b.b + c.b) / 3)
            if (this@PisteMalachiteFinale.joint) { val m = couv(f[1], 2.2); if (m > 0) r = Rgb.mix(r, joint, 0.85 * m) }
            r
        }
    }
}

// ------------------------------------------------------------------ fonds clairs

/**
 * Fond des décors clairs (31 décembre, question soulevée par Claude) : l'anse et l'intérieur du mug restent blanc
 * brillant. ACTUEL : ivoire de la première version ; BLANC_CASSE : à peine cassé, proche du blanc du mug ;
 * IVOIRE_SOUTENU : ivoire franc, qui se lit comme une couleur voulue.
 */
enum class FondClair(val suffixe: String, val nom: String) {
    ACTUEL("", ""), BLANC_CASSE("_blanc_casse", ", blanc cassé"), IVOIRE_SOUTENU("_ivoire_soutenu", ", ivoire soutenu")
}

// ------------------------------------------------------------------ 05 A quartzite affinée

class PisteQuartziteFinale(val graine: Long = 51, val fondClair: FondClair = FondClair.ACTUEL, val realisme2: Boolean = false) :
    PistePierre("05 A+ · Quartzite" + (if (realisme2) ", veines enrichies" else ", affiné") + fondClair.nom,
        if (!realisme2 && fondClair == FondClair.ACTUEL) "f05_quartzite"
        else "f05" + (when (fondClair) { FondClair.ACTUEL -> "b"; FondClair.BLANC_CASSE -> "c"; FondClair.IVOIRE_SOUTENU -> "d" }) + "_quartzite" + fondClair.suffixe,
        "#22221F", "#2B2A27", DisqueMedaillon.UNI) {

    /**
     * Famille de veines (version du 31 décembre, à la demande de Laetitia : plus réalistes, plus nombreuses).
     * La veine maîtresse suit un grand arc qui passe sous le médaillon de la colombe ; les autres suivent le même
     * arc avec leur propre courbure (0,45 à 1,35) et leur propre inclinaison, et dérivent lentement : elles se
     * rapprochent, se croisent ou s'écartent, comme dans une quartzite. Corps plats pour les veines secondaires
     * (un dégradé les faisait ressembler à des plis de soie). Les veines sont groupées en faisceaux, ce qui laisse de
     * grandes plages calmes.
     * Une veine : corps doux (largeur et opacité variables le long du tracé, qui naît et s'efface), et un fin
     * liseré plus sombre sur un de ses bords, par intermittence. Les veines « filets » n'ont que le liseré.
     */
    private class Veine(val niveau: Double, val corps: Double, val filet: Double, val opacite: Double, val derive: Double,
                        val l1: Double, val p1: Double, val l2: Double, val p2: Double, val cote: Double, val cle: Int,
                        val courbure: Double, val inclinaison: Double)

    private fun arc(x: Double) = 975 - 0.00026 * (x - 2116) * (x - 2116)
    private fun penteArc(x: Double) = -0.00052 * (x - 2116)
    private val t1: List<DoubleArray>
    private val veines: List<Veine>
    private val ivoire = Rgb.hex(when (fondClair) { FondClair.ACTUEL -> "#EFEEEA"; FondClair.BLANC_CASSE -> "#F7F7F4"; FondClair.IVOIRE_SOUTENU -> "#ECE6D9" })
    private val ivoire2 = Rgb.hex(when (fondClair) { FondClair.ACTUEL -> "#E8E7E2"; FondClair.BLANC_CASSE -> "#F1F1ED"; FondClair.IVOIRE_SOUTENU -> "#E5DED0" })
    private val voile = Rgb.hex(if (fondClair == FondClair.IVOIRE_SOUTENU) "#DCD5C8" else "#DAD8D2")
    private val corps = Rgb.hex(if (fondClair == FondClair.IVOIRE_SOUTENU) "#CBC3B5" else "#C9C6BF")
    private val taupe = Rgb.hex(if (fondClair == FondClair.IVOIRE_SOUTENU) "#8E877C" else "#8C8A85")
    private val sombre = Rgb.hex(if (fondClair == FondClair.IVOIRE_SOUTENU) "#655F56" else "#64625E")

    /**
     * Réalisme enrichi (realisme2, 31 décembre) : quatre fourches, petites veines qui quittent une veine, s'en
     * écartent et la rejoignent (comme les veines qui se dédoublent dans une quartzite) ; liserés sur les deux bords
     * de la veine maîtresse ; épaisseur des liserés variable le long du tracé.
     * Fourche : veine parente, x de départ, x d'arrivée, écart maximal (px, signé), corps, liseré.
     */
    private val fourches = listOf(doubleArrayOf(0.0, 300.0, 1250.0, -70.0, 14.0, 2.4), doubleArrayOf(0.0, 1900.0, 2700.0, 60.0, 10.0, 2.2),
        doubleArrayOf(3.0, 500.0, 1400.0, 55.0, 12.0, 2.2), doubleArrayOf(6.0, 1200.0, 2300.0, -45.0, 0.0, 2.0))

    init {
        val R = PyRandom(graine)
        t1 = listOf(doubleArrayOf(70.0, R.uniform(700.0, 900.0), R.uniform(0.0, 6.28)), doubleArrayOf(20.0, R.uniform(220.0, 320.0), R.uniform(0.0, 6.28)))
        // niveau (px au-dessus de l'arc si négatif), corps, filet, opacité, dérive
        val spec = listOf(
            doubleArrayOf(0.0, 175.0, 3.0, 0.9, 25.0),       // veine maîtresse
            doubleArrayOf(-75.0, 34.0, 2.4, 0.7, 45.0),      // compagne serrée
            doubleArrayOf(120.0, 22.0, 2.2, 0.55, 40.0),     // sous la maîtresse
            doubleArrayOf(-290.0, 60.0, 2.6, 0.6, 60.0),     // faisceau du milieu
            doubleArrayOf(-330.0, 12.0, 2.2, 0.5, 55.0),
            doubleArrayOf(-365.0, 0.0, 2.2, 0.0, 50.0),
            doubleArrayOf(-640.0, 40.0, 2.4, 0.45, 70.0),    // faisceau haut, discret
            doubleArrayOf(-170.0, 0.0, 2.0, 0.0, 70.0))      // filet isolé
        veines = spec.mapIndexed { n, v -> Veine(v[0], v[1], v[2], v[3], v[4], R.uniform(500.0, 900.0), R.uniform(0.0, 6.28),
            R.uniform(180.0, 320.0), R.uniform(0.0, 6.28), if (R.random() < 0.5) -1.0 else 1.0, 100 + 10 * n,
            if (n == 0) 1.0 else R.uniform(0.45, 1.35), if (n == 0) 0.0 else R.uniform(-0.12, 0.12)) }
    }

    private fun trace(t: List<DoubleArray>, u: Double): Double { var v = 0.0; for (a in t) v += a[0] * sin(u / a[1] + a[2]); return v }

    private fun centreVeine(v: Veine, x: Double, tr: Double) = 975 + v.courbure * (arc(x) - 975) + v.inclinaison * (x - 2116) + tr + v.niveau +
            v.derive * sin(x / v.l1 + v.p1) + 0.3 * v.derive * sin(x / v.l2 + v.p2)

    override fun pierre(t: ToileMug) = peindreMug(t, 0.003) { x, y, _ ->
        var c = Rgb.mix(ivoire, ivoire2, smoothstep(-0.2, 1.2, (x + 0.6 * y) / 3300))
        val tr = trace(t1, x)
        if (realisme2) for (f in fourches) {
            if (x <= f[1] || x >= f[2]) continue
            val v = veines[f[0].toInt()]
            val ecart = f[3] * sin(PI * (x - f[1]) / (f[2] - f[1])).pow(0.8)
            val d = (y - centreVeine(v, x, tr) - ecart) / kotlin.math.sqrt(1 + (v.courbure * penteArc(x) + v.inclinaison).pow(2))
            val vie = smoothstep(0.0, 0.15, (x - f[1]) / (f[2] - f[1])) * smoothstep(0.0, 0.15, (f[2] - x) / (f[2] - f[1]))
            if (f[4] > 0) { val m = 1 - smoothstep(f[4] / 2 - 3, f[4] / 2 + 3, abs(d)); if (m > 0) c = Rgb.mix(c, Rgb.mix(corps, voile, 0.4), 0.6 * m * vie) }
            val ml = couv(d - f[4] * 0.4, f[5]) * vie * smoothstep(0.3, 0.5, g1(x, 220.0, 700 + f[1].toInt()))
            if (ml > 0) c = Rgb.mix(c, taupe, 0.7 * ml)
        }
        for (v in veines) {
            // chaque veine a sa propre courbure et sa propre inclinaison : elles se croisent ou divergent par endroits
            val yc = centreVeine(v, x, tr)
            val norme = kotlin.math.sqrt(1 + (v.courbure * penteArc(x) + v.inclinaison).pow(2))
            val d = (y - yc) / norme
            if (abs(d) > v.corps * 0.9 + 12) continue
            val vie = smoothstep(0.25, 0.55, g1(x, 600.0, v.cle))                  // la veine naît et s'efface
            if (v.corps > 0) {
                val w = v.corps * (0.35 + 0.85 * smoothstep(0.15, 0.85, g1(x, 420.0, v.cle + 1)))
                val e0 = -w / 2 - 0.2 * w * (g1(x, 140.0, v.cle + 2) - 0.5); val e1 = w / 2 + 0.2 * w * (g1(x, 140.0, v.cle + 3) - 0.5)
                val f = min(8.0, w * 0.25)
                val dans = smoothstep(e0 - f, e0 + f, d) * (1 - smoothstep(e1 - f, e1 + f, d))
                if (dans > 0) {
                    val p = abs(d - (e0 + e1) / 2) / max(1.0, (e1 - e0) / 2)
                    val couche = 0.5 + 0.5 * sin((d - e0) / 9.0 + 3 * g1(x, 200.0, v.cle + 4))
                    val ton = if (v.corps > 100) Rgb.mix(corps, voile, smoothstep(0.4, 1.0, p) * 0.7 + 0.15 * couche)
                    else Rgb.mix(corps, voile, 0.45)           // veines secondaires : ton plat, sans effet de pli
                    c = Rgb.mix(c, ton, dans * v.opacite * (0.35 + 0.65 * vie))
                }
                // liseré sur un bord, par intermittence (sur les deux bords de la veine maîtresse en réalisme enrichi)
                val ep = if (realisme2) v.filet * (0.7 + 0.6 * g1(x, 180.0, v.cle + 7)) else v.filet
                val bord = if (v.cote > 0) e1 else e0
                val m = couv(d - bord, ep) * smoothstep(0.35, 0.55, g1(x, 300.0, v.cle + 5)) * vie
                if (m > 0) c = Rgb.mix(c, if (v.corps > 100) sombre else taupe, 0.75 * m)
                if (realisme2 && v.corps > 100) {
                    val m2 = couv(d - (if (v.cote > 0) e0 else e1), ep * 0.8) * smoothstep(0.4, 0.6, g1(x, 300.0, v.cle + 6)) * vie
                    if (m2 > 0) c = Rgb.mix(c, taupe, 0.7 * m2)
                }
                // brins internes de la veine maîtresse
                if (v.corps > 100) for ((n, b) in listOf(-0.18, 0.04, 0.22).withIndex()) {
                    val mb = couv(d - ((e0 + e1) / 2 + b * (e1 - e0)), 2.6) * smoothstep(0.32, 0.52, g1(x, 340.0, v.cle + 20 + n))
                    if (mb > 0) c = Rgb.mix(c, taupe, 0.65 * mb)
                }
            } else {
                val m = couv(d, v.filet) * smoothstep(0.4, 0.6, g1(x, 260.0, v.cle + 5)) * vie
                if (m > 0) c = Rgb.mix(c, taupe, 0.6 * m)
            }
        }
        c
    }
}

/** Repère tourné autour d'un point de passage. */
private class Axe2(a: Double, val px: Double, val py: Double) {
    val c = cos(a); val s = sin(a)
    fun u(x: Double, y: Double) = (x - px) * c + (y - py) * s
    fun v(x: Double, y: Double) = -(x - px) * s + (y - py) * c
}

// ------------------------------------------------------------------ 06 B ruban indigo

/**
 * Paramètres du 31 décembre : fondClair (voir FondClair) ; efface : le ruban fin naît et s'efface dans la surface
 * (essai ; la version où il traverse tout le mug reste la valeur par défaut) ; liseresDoux : les liserés ivoire
 * s'estompent progressivement quand le ruban s'affine (avant : ils s'arrêtaient net dès que le ruban passait sous
 * 70 px, défaut relevé par Laetitia ; false redonne l'ancien comportement).
 */
class PisteRubanIndigo(val graine: Long = 62, val fondClair: FondClair = FondClair.ACTUEL, val efface: Boolean = false, val liseresDoux: Boolean = true) :
    PistePierre("06 B+ · Ruban indigo" + fondClair.nom + (if (efface) ", ruban fin qui s'efface" else ""),
        "f06" + (when { efface -> "e"; fondClair == FondClair.BLANC_CASSE -> "c"; fondClair == FondClair.IVOIRE_SOUTENU -> "d"; else -> "" }) + "_indigo" + fondClair.suffixe + (if (efface) "_efface" else ""),
        "#141830", "#1A2038", DisqueMedaillon.UNI) {

    /**
     * Version du 31 décembre (remarques de Laetitia) : trois rubans d'une même famille, qui suivent un écoulement
     * commun en courbes lentes, se rapprochent et s'écartent ; plus de ruban fin oblique et rectiligne (il évoquait
     * une lame). Le ruban principal a huit brins de l'encre au bleu ardoise ; les deux autres, plus étroits et plus
     * clairs, en ont quatre et deux. Fins liserés ivoire entre les brins là où un ruban est assez large.
     */
    private class Ruban(val decal: Double, val derive: Double, val l: Double, val p: Double,
                        val wMin: Double, val wMax: Double, val lw: Double, val pw: Double, val bornes: DoubleArray, val brins: List<Rgb>)

    private val axe = Axe2(-0.42, 1250.0, 640.0)
    private val ph = DoubleArray(2)
    private val rubans: List<Ruban>
    private val fond = Rgb.hex(when (fondClair) { FondClair.ACTUEL -> "#F2EFEA"; FondClair.BLANC_CASSE -> "#F8F7F4"; FondClair.IVOIRE_SOUTENU -> "#EEE6D6" })
    private val fond2 = Rgb.hex(when (fondClair) { FondClair.ACTUEL -> "#ECE9E3"; FondClair.BLANC_CASSE -> "#F3F2EE"; FondClair.IVOIRE_SOUTENU -> "#E7DECC" })

    private fun bornes(largeurs: List<Double>): DoubleArray {
        val tot = largeurs.sum(); var acc = -1.0
        return DoubleArray(largeurs.size + 1) { if (it == 0) -1.0 else { acc += 2 * largeurs[it - 1] / tot; acc } }
    }

    init {
        val R = PyRandom(graine)
        ph[0] = R.uniform(0.0, 6.28); ph[1] = R.uniform(0.0, 6.28)
        val hex = { l: List<String> -> l.map { Rgb.hex(it) } }
        rubans = listOf(
            // le plus clair et le plus fin d'abord : le ruban principal passe par-dessus
            Ruban(240.0, 130.0, R.uniform(800.0, 1000.0), R.uniform(0.0, 6.28), 10.0, 44.0, R.uniform(380.0, 480.0), R.uniform(0.0, 6.28),
                bornes(listOf(1.0, 0.6)), hex(listOf("#8A93AB", "#56628F"))),
            Ruban(-190.0, 95.0, R.uniform(650.0, 800.0), R.uniform(0.0, 6.28), 18.0, 95.0, R.uniform(420.0, 520.0), R.uniform(0.0, 6.28),
                bornes(listOf(0.8, 0.4, 1.0, 0.5)), hex(listOf("#2F3A6E", "#8A93AB", "#3E4A80", "#56628F"))),
            Ruban(0.0, 0.0, 1.0, 0.0, 34.0, 230.0, 540.0, R.uniform(0.0, 6.28),
                bornes(listOf(0.9, 0.35, 1.3, 0.25, 0.7, 0.3, 1.1, 0.5)), hex(listOf("#1B2140", "#3E4A80", "#232B55", "#8A93AB", "#2F3A6E", "#56628F", "#1B2140", "#2F3A6E"))))
    }

    /** Écoulement commun : courbes lentes uniquement. */
    private fun centre(u: Double) = 85 * sin(u / 820 + ph[0]) + 22 * sin(u / 330 + ph[1])

    override fun pierre(t: ToileMug) = peindreMug(t, 0.002) { x, y, _ ->
        var c = Rgb.mix(fond, fond2, smoothstep(0.0, 1.0, y / 1050 * 0.6 + x / 2700 * 0.4))
        val u = axe.u(x, y); val v = axe.v(x, y) - centre(u)
        for ((n, r) in rubans.withIndex()) {
            var w = r.wMin + (r.wMax - r.wMin) * (0.5 + 0.5 * sin(u / r.lw + r.pw)).pow(1.6)
            if (efface && n == 0) w *= smoothstep(-1300.0, -500.0, u) * (1 - smoothstep(500.0, 1300.0, u))
            if (w < 0.8) continue
            val d = v - r.decal - r.derive * sin(u / r.l + r.p)
            val dans = 1 - smoothstep(w / 2 - 0.7, w / 2 + 0.7, abs(d))
            if (dans <= 0) continue
            val p = (2 * d / w).coerceIn(-1.0, 1.0)
            var i = 0; while (i < r.brins.size - 1 && p > r.bornes[i + 1]) i++
            var b = r.brins[i]
            val dist = abs(p - r.bornes[i]) * w / 2
            if (liseresDoux) {
                val k = smoothstep(45.0, 115.0, w)                       // le liseré s'estompe progressivement
                if (k > 0 && i > 0 && dist < 2.5) b = Rgb.mix(b, fond, 0.85 * k * (1 - smoothstep(1.5, 2.5, dist)))
            } else if (w > 70 && i > 0 && dist < 2.5) b = Rgb.mix(b, fond, 0.85 * (1 - smoothstep(1.5, 2.5, dist)))
            c = Rgb.mix(c, b, dans)
        }
        c
    }
}

// ------------------------------------------------------------------ décors retenus

/**
 * Les trois décors retenus par Laetitia le 31 décembre 2026 :
 * - malachite douce, dos calme, avec la ligne de rencontre des deux systèmes de bandes ;
 * - quartzite aux veines enrichies, sur fond blanc cassé ;
 * - ruban indigo, liserés progressifs, sur fond blanc cassé (le ruban fin traverse tout le mug).
 * Les autres variantes restent disponibles par les paramètres des classes.
 */
object DecorsRetenus {
    fun malachite() = PisteMalachiteFinale(douce = true, dosCalme = true, joint = true)
    fun quartzite() = PisteQuartziteFinale(fondClair = FondClair.BLANC_CASSE, realisme2 = true)
    fun indigo() = PisteRubanIndigo(fondClair = FondClair.BLANC_CASSE)
    fun tous(): List<() -> PisteMug> = listOf({ malachite() }, { quartzite() }, { indigo() })
}

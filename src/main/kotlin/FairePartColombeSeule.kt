/*
 * FairePartColombeSeule.kt — propositions « colombe seule » (17 décembre 2026, soir).
 *
 * Pistes radicalement différentes des deux finalistes : ni ogive ni médaillon, seulement la colombe B2 et son rameau,
 * incrustés sur un fond qui porte à lui seul la composition. Huit directions (A à H, celles du brief des fonds), chacune
 * en deux lectures :
 *   V — vitrail : le fond est découpé en pièces de verre serties de plomb (rose prune #9E4C72, 1,2 u), chaque pièce
 *       avec sa teinte, un très léger biseau le long du plomb et une nuance propre ;
 *   G — graphique contemporain : même géométrie, mais sans plomb ; traits fins ton sur ton, aplats et dégradés doux.
 * Dans les deux cas, le fond s'organise autour de la colombe (zone claire derrière elle, lignes de force qui suivent
 * l'axe de son vol, de la queue en bas à gauche vers le rameau en haut à droite) et s'approfondit vers les bords.
 *
 * La colombe est celle de B2 (plumage 1,45, grisaille #DCCBC9, traits, ombre 0,09), à la même échelle (0,64) que dans
 * les finalistes, remontée de 30 u puisqu'il n'y a plus d'hostie au-dessus d'elle.
 *
 * Toutes les couleurs se calculent en OKLab (clarté et saturation ; aucune couleur n'est mêlée de blanc).
 * Lancement : flèche verte à côté de `object FairePartColombeSeuleProgramme` (en bas). Aperçus 141 mm, sans fond
 * perdu, dans exports/faire-part-colombe/colombe-seule/. Arguments facultatifs : dossier, puis codes (ex. A_V C_G).
 */

import FairePartOutils.Toile
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object FairePartColombeSeule {

    // ------------------------------------------------------------------ réglages communs
    const val DY_COLOMBE = -30.0                 // u : la colombe remonte (plus d'hostie au-dessus)
    const val PLOMB = "#9E4C72"; const val LARGEUR_PLOMB = 1.2
    /** Rampe de teintes, du plus clair (derrière la colombe) au plus profond (bords). */
    private val RAMPE = listOf("#FBEBEE", "#F7DADF", "#F1C5CE", "#E9AFBF").map { lab(FairePartOutils.rvb(it)) }
    private val ACCENT = lab(FairePartOutils.rvb("#D380A7"))   // touche framboise (archivolte de F1-A)

    // Zone de la colombe (après remontée) : ellipse alignée sur l'axe du vol. Emprise mesurée : x 150–470, y 186–444.
    const val CX = 300.0; const val CY = 305.0; const val AXE = -0.66     // rad : vers le haut à droite (≈ −38°)
    const val DEMI_AXE = 235.0; const val DEMI_LARGEUR = 175.0
    /** Teinte de la zone claire derrière la colombe : assez rosée pour que la colombe ivoire s'en détache. */
    const val HALO = 0.18
    private val CA = cos(AXE); private val SA = sin(AXE)

    // ------------------------------------------------------------------ outils
    private fun hache(i: Int, j: Int, g: Int): Double {
        var h = i * 374761393 + j * 668265263 + g * 1442695041
        h = (h xor (h ushr 13)) * 1274126177; h = h xor (h ushr 16)
        return (h and 0x7fffffff) / 2147483647.0
    }
    private fun hacheL(r: Long) = hache((r and 0xffffffffL).toInt(), (r ushr 32).toInt(), 991)
    private fun bruit(x: Double, y: Double, g: Int): Double {
        val i = floor(x).toInt(); val j = floor(y).toInt(); var fx = x - i; var fy = y - j
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy)
        val a = hache(i, j, g); val b = hache(i + 1, j, g); val c = hache(i, j + 1, g); val d = hache(i + 1, j + 1, g)
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy
    }
    private fun lisse(x: Double, a: Double, b: Double): Double { val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }
    private fun trait(d: Double, demi: Double) = exp(-(d / demi).let { it * it })
    private fun deforme(x: Double, y: Double, amp: Double, g: Int, echelle: Double = 130.0) =
        doubleArrayOf(x + amp * (bruit(x / echelle, y / echelle, g) - 0.5) * 2, y + amp * (bruit(x / echelle + 7.3, y / echelle + 2.1, g + 1) - 0.5) * 2)
    private fun smin(a: Double, b: Double, k: Double): Double { val m = min(a, b); return m - k * ln(exp(-(a - m) / k) + exp(-(b - m) / k)) }

    /** Repère du vol : u le long de l'axe (vers le rameau), v perpendiculaire (vers le bas à droite). */
    private fun u(x: Double, y: Double) = (x - CX) * CA + (y - CY) * SA
    private fun v(x: Double, y: Double) = -(x - CX) * SA + (y - CY) * CA
    /** Distance elliptique normalisée à la zone de la colombe (1 = bord de la zone), bord légèrement ondulé. */
    fun q(x: Double, y: Double): Double {
        val a = u(x, y) / DEMI_AXE; val b = v(x, y) / DEMI_LARGEUR; val th = atan2(b, a)
        return sqrt(a * a + b * b) / (1 + 0.035 * sin(3 * th + 1.0) + 0.025 * sin(5 * th + 2.0))
    }
    /** Distance signée (u) au bord de la zone, positive à l'extérieur, avec un facteur d'échelle de la zone. */
    private fun distZone(x: Double, y: Double, echelle: Double = 1.0): Double {
        val e = 0.5; val g = hypot(q(x + e, y) - q(x - e, y), q(x, y + e) - q(x, y - e)) / (2 * e)
        return (q(x, y) - echelle) / max(g, 1e-6)
    }

    // ------------------------------------------------------------------ OKLab
    private fun lin(c: Float): Double { val v = c.toDouble(); return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
    private fun gam(v: Double): Float { val x = if (v <= 0.0031308) 12.92 * v else 1.055 * max(v, 0.0).pow(1 / 2.4) - 0.055; return x.toFloat().coerceIn(0f, 1f) }
    fun lab(c: FloatArray): DoubleArray {
        val r = lin(c[0]); val g = lin(c[1]); val b = lin(c[2])
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b); val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s, 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
    }
    private fun versRvb(L: Double, A: Double, B: Double, p: FloatArray, i: Int) {
        val l2 = L + 0.3963377774 * A + 0.2158037573 * B; val m2 = L - 0.1055613458 * A - 0.0638541728 * B; val s2 = L - 0.0894841775 * A - 1.2914855480 * B
        val l3 = l2 * l2 * l2; val m3 = m2 * m2 * m2; val s3 = s2 * s2 * s2
        p[3 * i] = gam(4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3)
        p[3 * i + 1] = gam(-1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3)
        p[3 * i + 2] = gam(-0.0042119332 * l3 - 0.7034165438 * m3 + 1.7076875770 * s3)
    }
    private fun rampe(t: Double, o: DoubleArray) {
        val x = t.coerceIn(0.0, 1.0) * (RAMPE.size - 1); val k = min(floor(x).toInt(), RAMPE.size - 2); val f = x - k
        for (c in 0..2) o[c] = RAMPE[k][c] + (RAMPE[k + 1][c] - RAMPE[k][c]) * f
    }

    // ------------------------------------------------------------------ échantillon de fond
    /**
     * Ce que chaque direction calcule en un point (en u) :
     *  region  identifiant de la pièce (vitrail) ou de la zone ;
     *  bord    distance (u) au plomb le plus proche (vitrail) ; infini s'il n'y en a pas ;
     *  ligne   distance (u) au trait fin le plus proche (graphique) ; infini s'il n'y en a pas ;
     *  teinte  position dans la rampe (0 = clair, 1 = profond) ; accent = touche framboise ;
     *  modele  nuance à l'intérieur de la pièce ou de la zone (points de clarté OKLab).
     */
    class Point {
        var region = 0L; var bord = Double.MAX_VALUE; var ligne = Double.MAX_VALUE
        var teinte = 0.0; var accent = false; var modele = 0.0
        fun raz() { region = 0L; bord = Double.MAX_VALUE; ligne = Double.MAX_VALUE; teinte = 0.0; accent = false; modele = 0.0 }
    }
    fun interface Dessin { fun eval(x: Double, y: Double, vitrail: Boolean, p: Point) }

    // ------------------------------------------------------------------ Voronoï pondéré autour de la colombe
    class Site(val x: Double, val y: Double, val poids: Double, val ton: Double, val q: Double, var accent: Boolean = false)
    private fun sites(graine: Int, espPres: Double, espLoin: Double, exclusion: Double, nAccents: Int): List<Site> {
        val rnd = java.util.Random(graine.toLong()); val l = mutableListOf<Site>()
        repeat(40000) {
            val x = -70 + rnd.nextDouble() * 764; val y = -70 + rnd.nextDouble() * 764; val qq = q(x, y)
            if (qq < exclusion) return@repeat
            val esp = espPres + (espLoin - espPres) * lisse(qq, 1.0, 2.6)
            if (l.any { hypot(it.x - x, it.y - y) < 0.5 * (esp + espPres + (espLoin - espPres) * lisse(it.q, 1.0, 2.6)) }) return@repeat
            l += Site(x, y, rnd.nextDouble() * 9, rnd.nextDouble() * 2 - 1, qq)
        }
        l.withIndex().filter { it.value.q > 1.9 && it.value.x in 20.0..604.0 && it.value.y in 20.0..604.0 }.shuffled(rnd).take(nAccents).forEach { it.value.accent = true }
        return l
    }
    private class Plus(var i1: Int = -1, var d1: Double = 0.0, var d2: Double = 0.0, var front: Double = 0.0)
    private fun plusProches(ss: List<Site>, x: Double, y: Double, r: Plus, doux: Double = 0.0) {
        var i1 = -1; var d1 = Double.MAX_VALUE; var d2 = Double.MAX_VALUE
        val d = DoubleArray(ss.size)
        for ((i, s) in ss.withIndex()) {
            val dd = hypot(x - s.x, y - s.y) - s.poids; d[i] = dd
            if (dd < d1) { d2 = d1; d1 = dd; i1 = i } else if (dd < d2) d2 = dd
        }
        r.i1 = i1; r.d1 = d1; r.d2 = d2
        r.front = if (doux <= 0) (d2 - d1) / 2 else {
            var somme = 0.0; for (i in d.indices) if (i != i1) somme += exp(-(d[i] - d1) / (2 * doux))
            -doux * ln(somme)
        }
    }

    // ================================================================== A — Voronoï organique
    val A = { val ss = sites(11, 125.0, 72.0, 1.05, 3)
        Dessin { x, y, vit, p ->
            val dz = distZone(x, y, 1.08)
            if (dz < 0) { p.region = 0; p.bord = -dz; p.ligne = -dz; p.teinte = HALO; return@Dessin }
            val w = deforme(x, y, 10.0, 3); val r = Plus(); plusProches(ss, w[0], w[1], r); val s = ss[r.i1]
            p.region = r.i1 + 1L; p.bord = min(r.front, dz); p.ligne = p.bord
            p.teinte = (0.22 + 0.62 * lisse(s.q, 1.0, 2.7) + 0.12 * s.ton).coerceIn(0.05, 1.0); p.accent = s.accent
        }
    }

    // ================================================================== B — Voronoï fluide, biomorphique
    val B = { val ss = sites(23, 135.0, 82.0, 1.05, 2)
        Dessin { x, y, vit, p ->
            val g = 4.0                                                    // demi-largeur de la membrane
            val w = deforme(x, y, 16.0, 5); val r = Plus(); plusProches(ss, w[0], w[1], r, doux = 7.0)
            val e = smin(r.front, distZone(x, y, 1.05), 6.0)
            if (e < g) { p.region = 0; p.bord = g - e; p.ligne = g - e; p.teinte = HALO; return@Dessin }  // membrane et zone claire
            val s = ss[r.i1]
            p.region = r.i1 + 1L; p.bord = e - g; p.ligne = e - g; p.accent = s.accent
            p.teinte = (0.3 + 0.58 * lisse(s.q, 1.0, 2.7) + 0.1 * s.ton).coerceIn(0.1, 1.0)
            p.modele = -0.028 * exp(-(e - g) / 7.0) + 0.012 * lisse(e - g, 10.0, 45.0)       // cabochon : bord plus profond, cœur lumineux
        }
    }

    // ================================================================== C — Ondulations topographiques
    val C = {
        val p2 = doubleArrayOf(640.0, 650.0, 0.32, 125.0); val p3 = doubleArrayOf(-20.0, -10.0, 0.26, 110.0)
        fun f(x: Double, y: Double): Double {
            val w = deforme(x, y, 22.0, 9, 160.0); val qq = q(w[0], w[1])
            return exp(-0.42 * qq * qq) + listOf(p2, p3).sumOf { it[2] * exp(-((w[0] - it[0]).let { a -> a * a } + (w[1] - it[1]).let { a -> a * a }) / (2 * it[3] * it[3])) }
        }
        val plateau = exp(-0.42 * 1.12 * 1.12); val pas = 0.056
        Dessin { x, y, vit, p ->
            val fv = f(x, y); val gr = max(hypot(f(x + 0.5, y) - f(x - 0.5, y), f(x, y + 0.5) - f(x, y - 0.5)), 1e-6)
            val k = (plateau - fv) / pas
            if (k < 0) { p.region = 0; p.bord = -k * pas / gr; p.ligne = p.bord; p.teinte = HALO; p.modele = 0.01 * min(-k, 1.0); return@Dessin }
            val b = floor(k).toInt(); val dIso = min(k - b, b + 1 - k) * pas / gr
            p.ligne = dIso; p.teinte = (0.08 + 0.9 * (k / 9.0)).coerceIn(0.0, 1.0) + (if (b % 2 == 0) 0.04 else -0.03)
            if (vit) {
                val th = atan2(y - CY, x - CX); val rr = hypot(x - CX, y - CY); val n = 4 + 2 * b; val pa = 2 * PI / n; val off = b * 0.9
                val j = Math.floorMod(Math.round((th - off) / pa).toInt(), n); val dth = (th - off) - Math.round((th - off) / pa) * pa
                p.region = (b + 1L) * 1000 + j; p.bord = min(dIso, rr * abs(sin(dth)))
                p.accent = b in 3..9 && hacheL(p.region) < 0.05
                p.teinte = (0.08 + 0.9 * ((b + 0.5) / 9.0)).coerceIn(0.0, 1.0) + (if (b % 2 == 0) 0.04 else -0.03)
            } else { p.region = b + 1L; p.modele = 0.012 * (k - b - 0.5) }
        }
    }

    // ================================================================== D — Formes biomorphiques superposées
    val D = {
        class Forme(val x: Double, val y: Double, val r: Double, val a2: Double, val p2: Double, val a3: Double, val p3: Double, val contour: Boolean)
        val formes = listOf(
            Forme(-30.0, 20.0, 250.0, 0.09, 0.6, 0.05, 2.0, true), Forme(650.0, -40.0, 290.0, 0.10, 1.8, 0.05, 0.3, false),
            Forme(660.0, 570.0, 275.0, 0.08, 2.6, 0.06, 1.1, true), Forme(-50.0, 660.0, 265.0, 0.10, 0.2, 0.05, 2.9, false),
            Forme(330.0, 770.0, 235.0, 0.09, 1.2, 0.06, 0.7, true), Forme(705.0, 300.0, 150.0, 0.12, 0.4, 0.05, 1.6, false))
        Dessin { x, y, vit, p ->
            var masque = 0L; var n = 0; var bord = Double.MAX_VALUE; var ligne = Double.MAX_VALUE; var profond = 0.0
            for ((i, f) in formes.withIndex()) {
                val th = atan2(y - f.y, x - f.x); val rr = f.r * (1 + f.a2 * sin(2 * th + f.p2) + f.a3 * sin(3 * th + f.p3))
                val d = hypot(x - f.x, y - f.y) - rr
                if (d < 0) { masque = masque or (1L shl i); n++; profond += lisse(-d, 0.0, 140.0) }
                bord = min(bord, abs(d)); if (f.contour) ligne = min(ligne, abs(d))
            }
            p.region = masque; p.bord = bord; p.ligne = ligne
            p.teinte = if (n == 0) HALO + 0.15 * lisse(q(x, y), 1.0, 2.6) else (0.2 + 0.32 * n + 0.04 * (masque % 3)).coerceIn(0.0, 1.0)
            p.modele = -0.012 * profond                                  // chaque forme se creuse doucement vers son cœur
            p.accent = masque == ((1L shl 2) or (1L shl 4)) || masque == ((1L shl 1) or (1L shl 5))
        }
    }

    // ================================================================== E — Rubans fluides
    val E = {
        class Ruban(val v0: Double, val amp: Double, val onde: Double, val ph: Double, val larg: Double, val teinte: Double)
        val rubans = listOf(Ruban(-250.0, 24.0, 520.0, 0.4, 36.0, 0.62), Ruban(178.0, 26.0, 560.0, 2.1, 42.0, 0.55), Ruban(292.0, 20.0, 480.0, 1.3, 28.0, 0.72))
        val seg = 88.0
        Dessin { x, y, vit, p ->
            val w = deforme(x, y, 6.0, 17); val uu = u(w[0], w[1]); val vv = v(w[0], w[1])
            var cote = 0L; var bordR = Double.MAX_VALUE
            for ((k, r) in rubans.withIndex()) {
                val c = r.v0 + r.amp * sin(2 * PI * uu / r.onde + r.ph); val pente = r.amp * 2 * PI / r.onde * cos(2 * PI * uu / r.onde + r.ph)
                val larg = r.larg * (0.8 + 0.2 * sin(2 * PI * uu / (1.7 * r.onde) + r.ph))
                val d = (vv - c) / sqrt(1 + pente * pente)
                if (abs(d) < larg / 2) {
                    val t = d / larg + 0.5; val s = floor((uu + k * 37.0) / seg); val ds = min(uu + k * 37.0 - s * seg, (s + 1) * seg - uu - k * 37.0)
                    p.region = 100000L * (k + 1) + (s.toLong() + 50); p.bord = if (vit) min(larg / 2 - abs(d), ds) else larg / 2 - abs(d); p.ligne = larg / 2 - abs(d)
                    p.teinte = r.teinte; p.modele = -0.035 + 0.045 * t; p.accent = vit && k == 1 && (s.toInt() == 1 || s.toInt() == -3) || vit && k == 2 && s.toInt() == -1
                    return@Dessin
                }
                if (d > 0) cote = cote or (1L shl k); bordR = min(bordR, abs(d) - larg / 2)
            }
            val dehors = cote == 0L || cote == 7L                         // bandes extérieures : coupées en grandes pièces
            p.teinte = HALO + 0.5 * lisse(abs(vv) - 60, 90.0, 380.0); p.ligne = bordR
            if (vit && dehors) {
                val s = floor(uu / 175.0); val ds = min(uu - s * 175, (s + 1) * 175 - uu)
                p.region = cote * 1000 + s.toLong() + 50; p.bord = min(bordR, ds)
            } else { p.region = cote * 1000; p.bord = bordR }
        }
    }

    // ================================================================== F — Géométrie organique architecturale (gloire)
    val F = {
        val largeurs = doubleArrayOf(24.0, 28.0, 34.0, 40.0, 48.0, 58.0, 70.0, 84.0, 100.0, 120.0)
        val rayons = DoubleArray(largeurs.size + 1).also { it[0] = 212.0; for (k in largeurs.indices) it[k + 1] = it[k] + largeurs[k] }
        val rnd = java.util.Random(41); val debut = DoubleArray(rayons.size) { rnd.nextDouble() * 2 * PI }; val etendue = DoubleArray(rayons.size) { 1.4 + rnd.nextDouble() * 2.6 }
        val echelle = sqrt(DEMI_AXE * DEMI_LARGEUR)
        fun dans(k: Int, th: Double): Double { var da = th - debut[k]; while (da < 0) da += 2 * PI; return if (da > etendue[k]) 0.0 else lisse(da, 0.0, 0.15) * (1 - lisse(da, etendue[k] - 0.15, etendue[k])) }
        Dessin { x, y, vit, p ->
            val qq = q(x, y); val e = 0.5; val g = hypot(q(x + e, y) - q(x - e, y), q(x, y + e) - q(x, y - e)) / (2 * e) * echelle
            val rho = qq * echelle; val th = atan2(v(x, y), u(x, y))
            if (rho < rayons[0]) { p.region = 0; p.bord = (rayons[0] - rho) / g; p.ligne = p.bord; p.teinte = HALO; return@Dessin }
            var k = 0; while (k < largeurs.size - 1 && rho >= rayons[k + 1]) k++
            val dAnneau = min(rho - rayons[k], rayons[k + 1] - rho) / g
            p.teinte = (0.12 + 0.075 * k + (if (k % 2 == 1) 0.1 else 0.0)).coerceIn(0.0, 1.0)
            if (vit) {
                val n = 9 + 3 * k; val pa = 2 * PI / n; val off = k * 0.5; val jj = Math.round((th - off) / pa)
                p.region = (k + 1L) * 1000 + Math.floorMod(jj.toInt(), n); p.bord = min(dAnneau, rho * abs(sin((th - off) - jj * pa)) / (g * 1.0))
                p.accent = (k == 3 || k == 6) && hacheL(p.region) < 0.18
            } else {
                // traits fins sur les bords d'anneaux, seulement sur leur étendue ; deux bandes teintées
                p.region = k + 1L; p.teinte = 0.12 + 0.06 * k
                val l0 = if (dans(k, th) > 0.5) (rho - rayons[k]) / g else Double.MAX_VALUE
                val l1 = if (dans(k + 1, th) > 0.5) (rayons[k + 1] - rho) / g else Double.MAX_VALUE
                p.ligne = min(l0, l1); if (k == 2 || k == 5) p.modele = -0.03 * dans(k, th + 0.7)
            }
        }
    }

    // ================================================================== G — Dégradés cellulaires (lumière venue de la colombe)
    val G = { val ss = sites(57, 140.0, 112.0, 1.08, 2)
        Dessin { x, y, vit, p ->
            val dz = distZone(x, y, 1.08)
            if (dz < 0) { p.region = 0; p.bord = -dz; p.ligne = Double.MAX_VALUE; p.teinte = HALO; return@Dessin }
            val w = deforme(x, y, 12.0, 13); val r = Plus(); plusProches(ss, w[0], w[1], r); val s = ss[r.i1]
            p.region = r.i1 + 1L; p.bord = min(r.front, dz); p.ligne = Double.MAX_VALUE; p.accent = s.accent
            p.teinte = (0.25 + 0.6 * lisse(s.q, 1.0, 2.7) + 0.08 * s.ton).coerceIn(0.05, 1.0)
            val dx = s.x - CX; val dy = s.y - CY; val n = max(hypot(dx, dy), 1.0)
            val proj = ((x - s.x) * dx + (y - s.y) * dy) / n / 70.0                    // > 0 : côté opposé à la colombe
            p.modele = -0.045 * proj.coerceIn(-1.2, 1.2)
        }
    }

    // ================================================================== H — Abstraction éditoriale
    val H = {
        val soleil = doubleArrayOf(395.0, 250.0, 190.0); val masse = doubleArrayOf(30.0, 650.0, 300.0); val point = doubleArrayOf(548.0, 548.0, 30.0)
        val rAnneau = 228.0
        Dessin { x, y, vit, p ->
            val ds = hypot(x - soleil[0], y - soleil[1]); val dSol = ds - soleil[2]; val dMas = hypot(x - masse[0], y - masse[1]) - masse[2]
            val dPt = hypot(x - point[0], y - point[1]) - point[2]
            val th = atan2(y - soleil[1], x - soleil[0])                                // anneau ouvert : au-dessus du soleil, loin de la colombe
            val ouvert = th in -2.5..-0.3
            val dAn = abs(ds - rAnneau) - 5.0
            val dansAnneau = ouvert && dAn < 0
            var m = 0L; if (dSol < 0) m = m or 1; if (dMas < 0) m = m or 2; if (dPt < 0) m = m or 4; if (dansAnneau) m = m or 8
            var bord = min(abs(dSol), min(abs(dMas), abs(dPt)))
            if (ouvert) bord = min(bord, abs(dAn))
            // extrémités de l'anneau ouvert
            if (dAn < 0) { val e1 = ds * abs(sin(th + 2.5)); val e2 = ds * abs(sin(th + 0.3)); if (abs(th + 2.5) < 0.2) bord = min(bord, e1); if (abs(th + 0.3) < 0.2) bord = min(bord, e2) }
            p.teinte = when {
                m and 4L != 0L -> 0.6; m and 8L != 0L -> 0.55
                m and 1L != 0L && m and 2L != 0L -> 0.5; m and 1L != 0L -> HALO - 0.03; m and 2L != 0L -> 0.78
                else -> 0.36 + 0.12 * lisse(x + y, 500.0, 1100.0)
            }
            p.accent = m and 4L != 0L
            p.modele = if (m and 1L != 0L) 0.012 * (1 - lisse(ds, 0.0, soleil[2])) else 0.0
            if (vit && m == 0L) {                                                         // deux plombs droits découpent le fond
                val dV = abs(x - 528.0); val dH = abs(y - 112.0)
                m = m or (if (x > 528) 16L else 0L) or (if (y < 112) 32L else 0L); bord = min(bord, min(dV, dH))
            }
            p.region = m; p.bord = bord
            p.ligne = if (vit) bord else if (th in -1.2..0.9) min(abs(ds - 252.0), abs(ds - 268.0)) else Double.MAX_VALUE   // deux arcs fins à droite
        }
    }

    data class Direction(val code: String, val titre: String, val fabrique: () -> Dessin, val idee: String)
    val DIRECTIONS = listOf(
        Direction("A", "Voronoï organique", A, "Une grande pièce claire derrière la colombe ; autour, des cellules aux bords courbes, plus grandes près d'elle, plus petites et plus profondes vers les bords ; trois touches framboise."),
        Direction("B", "Voronoï fluide, biomorphique", B, "Cabochons arrondis séparés par une membrane claire qui rejoint la zone de la colombe ; cœur lumineux, bord plus profond."),
        Direction("C", "Ondulations topographiques", C, "La colombe sur le sommet d'un relief allongé dans l'axe de son vol ; courbes de niveau de plus en plus profondes, deux sommets secondaires dans les coins. Vitrail : bandes coupées en pièces décalées."),
        Direction("D", "Formes biomorphiques superposées", D, "Six grandes formes souples venues des bords, qui se recouvrent comme des verres teintés superposés ; la colombe dans la clairière centrale."),
        Direction("E", "Rubans fluides", E, "Trois rubans qui suivent l'axe du vol, deux sous la colombe et un au-dessus des ailes, chacun dégradé d'un bord à l'autre ; deux bandes extérieures plus profondes."),
        Direction("F", "Géométrie organique architecturale", F, "Une gloire d'anneaux imparfaits autour de la colombe, de plus en plus larges vers les bords. Vitrail : anneaux coupés en claveaux décalés. Graphique : arcs fins partiels et deux bandes."),
        Direction("G", "Dégradés cellulaires", G, "Grandes cellules sans trait (graphique) ou serties (vitrail), chacune plus claire du côté de la colombe, comme éclairée par elle."),
        Direction("H", "Abstraction éditoriale", H, "Un grand disque clair décalé derrière la tête et le rameau, une masse profonde en bas à gauche, un anneau ouvert au-dessus et un point framboise ; vide et matière."),
    )

    // ================================================================== rendu
    private val PLOMB_RVB = FairePartOutils.rvb(PLOMB)

    fun rendre(d: Direction, vitrail: Boolean): Toile {
        val s = FairePartRendu.S; val n = (FairePartRendu.CARTE * s).toInt(); val t = Toile(n, n); val dessin = d.fabrique()
        IntStream.range(0, n).parallel().forEach { j ->
            val p = Point(); val c = DoubleArray(3)
            for (i in 0 until n) {
                val x = (i + 0.5) / s; val y = (j + 0.5) / s; p.raz(); dessin.eval(x, y, vitrail, p)
                val lum = 0.012 * (1 - lisse(q(x, y), 0.7, 2.3))                         // lumière qui émane de la colombe
                val idx = j * n + i
                if (vitrail) {
                    if (p.accent) for (k in 0..2) c[k] = ACCENT[k] else rampe(p.teinte, c)
                    val dL = p.modele + 0.016 * (hacheL(p.region * 7919 + 13) - 0.5) * 2 + 0.008 * (bruit(x / 70, y / 70, 5) - 0.5) - 0.03 * exp(-p.bord / 2.2) + lum
                    val cfv = 1 + 3.0 * max(0.0, -p.modele)                                 // plus profond = plus saturé : jamais grisâtre
                    versRvb(c[0] + dL, c[1] * cfv, c[2] * cfv, t.p, idx)
                    val cov = ((LARGEUR_PLOMB / 2 - p.bord) * s + 0.5).coerceIn(0.0, 1.0).toFloat()
                    if (cov > 0f) for (k in 0..2) t.p[3 * idx + k] = t.p[3 * idx + k] * (1 - cov) + PLOMB_RVB[k] * cov
                } else {
                    rampe(p.teinte * 0.78, c); var cf = 1 + 3.0 * max(0.0, -p.modele * 0.8); var dL = p.modele * 0.8 + lum
                    if (p.accent) { cf *= 1.45; dL -= 0.045 }
                    val l = trait(p.ligne, 0.45); dL -= 0.05 * l; cf *= 1 + 0.2 * l
                    versRvb(c[0] + dL, c[1] * cf, c[2] * cf, t.p, idx)
                }
            }
        }
        t.quantifier()
        FairePartRendu.poserColombe(t, 0, (DY_COLOMBE * s).roundToInt(), true, 1.45, 0.09, "#DCCBC9", 3.0)
        return FairePartOutils.reduire(t, FairePartRendu.PX_APERCU, FairePartRendu.PX_APERCU)
    }
}

object FairePartColombeSeuleProgramme {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = java.io.File(args.getOrNull(0) ?: "exports/faire-part-colombe/colombe-seule")
        val codes = args.drop(1)
        println("Colombe seule : aperçus dans ${dossier.absolutePath}")
        for (d in FairePartColombeSeule.DIRECTIONS) for (vit in listOf(true, false)) {
            val code = d.code + if (vit) "_V" else "_G"
            if (codes.isNotEmpty() && code !in codes) continue
            val f = java.io.File(dossier, "${code}_apercu_141mm_300ppp.png")
            FairePartOutils.ecrirePng(FairePartColombeSeule.rendre(d, vit), f); println("  ${f.name}")
        }
        println("Terminé.")
    }
}
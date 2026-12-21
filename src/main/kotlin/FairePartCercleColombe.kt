/*
 * FairePartCercleColombe.kt — brief « exploration artistique des fonds autour du cercle et de la colombe » (18 déc. 2026).
 *
 * Motif central identique dans toutes les propositions : le cercle ivoire (hostie, soleil, lumière), la colombe B2 et son
 * rameau, à la place exacte des finalistes (colombe à l'échelle 0,64, non déplacée). Deux cercles, à la demande de Laetitia :
 *   F1 — le disque libre de F1-A (centre 262, 214 ; rayon 76 u, soit 34 mm de diamètre) ;
 *   H11 — le cercle de H11-A1 (centre 250, 233 ; rayon 142 u, soit 64 mm).
 * Le cercle est repris à l'identique des finalistes (même verre, même nacre, même lumière, même plomb de contour) :
 * il est copié, pixel pour pixel, de F1-A (finition FS) ou de H11-A1 (finition HS) rendus sans la colombe.
 * Halos, anneaux et couronne appartiennent au fond : ils varient d'une proposition à l'autre.
 *
 * Quatre familles, deux propositions chacune : A1 A2 (architecture organique), B1 B2 (matière et lumière),
 * C1 C2 (ondulations topographiques), D1 D2 (médaillon solaire contemporain).
 * Aucun effet de verre ni de plomb. Les traits fins s'effacent à l'approche de la colombe (zone de respiration).
 *
 * Lancement : flèche verte à côté de `object FairePartCercleColombeProgramme` (en bas). Aperçus 141 mm, sans fond perdu,
 * dans exports/faire-part-colombe/cercle-colombe/. Arguments facultatifs : dossier, puis codes (ex. A1_H11 D2_F1).
 *
 * Dépend de FairePartFondsEditoriaux.kt (atelier, formes), de FairePartRendu.kt (colombe, médaillon) et de
 * FairePartFinale.kt (finitions FS et HS).
 */

import FairePartFondsEditoriaux.Atelier
import FairePartFondsEditoriaux.K
import FairePartFondsEditoriaux.Mode
import FairePartFondsEditoriaux.N
import FairePartFondsEditoriaux.c
import FairePartFondsEditoriaux.degrade
import FairePartFondsEditoriaux.ferme
import FairePartFondsEditoriaux.trait
import FairePartFondsEditoriaux.ruban
import FairePartFondsEditoriaux.ouvert
import java.awt.Color
import java.awt.Graphics2D
import java.awt.MultipleGradientPaint
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Point2D
import java.awt.image.BufferedImage
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object FairePartCercleColombe {

    class Cercle(val code: String, val nom: String, val x: Double, val y: Double, val r: Double)
    val CERCLES = listOf(Cercle("F1", "disque de F1-A", 262.0, 214.0, 76.0), Cercle("H11", "cercle de H11-A1", 250.0, 233.0, 142.0))
    /**
     * Disques intermédiaires (20 décembre) : centre interpolé entre ceux de F1-A et de H11-A1 selon le rayon, rendu repris
     * du cercle de H11-A1 réduit à l'échelle (verre, nacre et plomb réduits dans la même proportion).
     */
    fun intermediaire(diametreMm: Int): Cercle {
        val r = diametreMm / 141.0 * 624 / 2; val t = (r - 76) / (142 - 76)
        return Cercle("D$diametreMm", "disque de $diametreMm mm", 262.0 + t * (250 - 262), 214.0 + t * (233 - 214), r)
    }
    val CERCLES_SELECTION = listOf(CERCLES[0], intermediaire(44), intermediaire(54), CERCLES[1])

    object T {
        const val IVOIRE = "#FBF4EC"; const val IVOIRE_CENTRE = "#FDF9F3"; const val IVOIRE_BORD = "#F4E7DE"
        const val CHAMPAGNE_ROSE_CLAIR = "#F8EBE5"; const val CHAMPAGNE_ROSE = "#F0D8CE"
        const val POUDRE_CLAIR = "#F7E1DF"; const val POUDRE = "#F2D2D3"; const val POUDRE_SOUTENU = "#EBC1C5"
        const val ROSE_ANCIEN = "#E1ADB2"; const val ROSE_ANCIEN_PROFOND = "#D39AA1"
        const val BOIS_DE_ROSE = "#C3898F"; const val BOIS_DE_ROSE_PROFOND = "#AD737B"
        const val FRAMBOISE = "#C2557D"; const val FRAMBOISE_DOUCE = "#D67C9E"
    }

    // ------------------------------------------------------------------ outils
    private fun lisse(x: Double, a: Double, b: Double): Double { val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }
    private fun hache(i: Int, j: Int, g: Int): Double {
        var h = i * 374761393 + j * 668265263 + g * 1442695041
        h = (h xor (h ushr 13)) * 1274126177; h = h xor (h ushr 16); return (h and 0x7fffffff) / 2147483647.0
    }
    private fun bruit(x: Double, g: Int): Double {                     // bruit lisse à une dimension (0..1)
        val i = floor(x).toInt(); var f = x - i; f = f * f * (3 - 2 * f); val a = hache(i, 0, g); return a + (hache(i + 1, 0, g) - a) * f
    }
    /** Bruit angulaire périodique (θ en radians), lisse, centré sur 0, amplitude ≈ ±1. */
    private fun ondulation(th: Double, frequence: Int, g: Int): Double {
        val x = (th / (2 * PI) + 1.0) % 1.0 * frequence; val i = floor(x).toInt(); var f = x - i; f = f * f * (3 - 2 * f)
        val a = hache(i % frequence, 0, g); val b = hache((i + 1) % frequence, 0, g); return (a + (b - a) * f) * 2 - 1
    }
    fun disque(x: Double, y: Double, r: Double) = Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r)
    /** Anneau (ou arc épais) entre r1 et r2, de l'angle a0 à a1 (radians, y vers le bas), extrémités effilées si demandé. */
    fun anneau(x: Double, y: Double, r1: Double, r2: Double, a0: Double, a1: Double, effile: Double = 0.0, forme: (Double) -> Double = { 0.0 }): Path2D.Double {
        val n = 720; val p = Path2D.Double(); val ext = ArrayList<DoubleArray>(); val int = ArrayList<DoubleArray>()
        for (k in 0..n) {
            val t = k.toDouble() / n; val th = a0 + (a1 - a0) * t
            val e = if (effile > 0) lisse(t, 0.0, effile) * (1 - lisse(t, 1 - effile, 1.0)) else 1.0
            val rm = (r1 + r2) / 2 + forme(th); val w = (r2 - r1) / 2 * e
            ext += doubleArrayOf(x + (rm + w) * cos(th), y + (rm + w) * sin(th)); int += doubleArrayOf(x + (rm - w) * cos(th), y + (rm - w) * sin(th))
        }
        p.moveTo(ext[0][0], ext[0][1]); for (q in ext.drop(1)) p.lineTo(q[0], q[1]); for (q in int.reversed()) p.lineTo(q[0], q[1]); p.closePath(); return p
    }
    /** Cercle déformé (rayon r(θ)), ouvert ou fermé, comme tracé. */
    fun cercleLibre(x: Double, y: Double, r: (Double) -> Double, a0: Double = 0.0, a1: Double = 2 * PI): Path2D.Double {
        val n = 900; val p = Path2D.Double()
        for (k in 0..n) { val th = a0 + (a1 - a0) * k / n; val rr = r(th); if (k == 0) p.moveTo(x + rr * cos(th), y + rr * sin(th)) else p.lineTo(x + rr * cos(th), y + rr * sin(th)) }
        if (a1 - a0 >= 2 * PI - 1e-9) p.closePath(); return p
    }
    private fun radial(x: Double, y: Double, r: Double, vararg arrets: Pair<Double, Color>) =
        RadialGradientPaint(Point2D.Double(x, y), r.toFloat(), arrets.map { it.first.toFloat() }.toFloatArray(), arrets.map { it.second }.toTypedArray(),
            MultipleGradientPaint.CycleMethod.NO_CYCLE)

    // ------------------------------------------------------------------ masques et effets supplémentaires
    private fun masque(forme: Shape, dx: Double = 0.0, dy: Double = 0.0): FloatArray {
        val im = BufferedImage(N, N, BufferedImage.TYPE_BYTE_GRAY); val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color.WHITE
        g.scale(K, K); g.translate(dx, dy); g.fill(forme); g.dispose()
        val b = (im.raster.dataBuffer as java.awt.image.DataBufferByte).data; return FloatArray(N * N) { (b[it].toInt() and 255) / 255f }
    }
    /** Flou gaussien ; au-delà de 20 px, calculé au quart de la résolution puis agrandi (bilinéaire) : même résultat visuel, bien plus rapide. */
    fun flou(m: FloatArray, sigmaPx: Double): FloatArray {
        if (sigmaPx <= 20) return FairePartOutils.flouGaussien(m, N, N, sigmaPx)
        val q = N / 4; val r = FloatArray(q * q)
        for (j in 0 until q) for (i in 0 until q) { var s = 0f; for (b in 0..3) for (a in 0..3) s += m[(4 * j + b) * N + 4 * i + a]; r[j * q + i] = s / 16 }
        val f = FairePartOutils.flouGaussien(r, q, q, sigmaPx / 4); val o = FloatArray(N * N)
        for (j in 0 until N) { val y = ((j + 0.5) / 4 - 0.5).coerceIn(0.0, q - 1.0); val j0 = min(y.toInt(), q - 2); val fy = (y - j0).toFloat()
            for (i in 0 until N) { val x = ((i + 0.5) / 4 - 0.5).coerceIn(0.0, q - 1.0); val i0 = min(x.toInt(), q - 2); val fx = (x - i0).toFloat()
                val a = f[j0 * q + i0] * (1 - fx) + f[j0 * q + i0 + 1] * fx; val b = f[(j0 + 1) * q + i0] * (1 - fx) + f[(j0 + 1) * q + i0 + 1] * fx
                o[j * N + i] = a * (1 - fy) + b * fy } }
        return o
    }
    /** Ombre intérieure : la forme est vue « en creux » sous le plan qui l'entoure ; ombre le long du bord tourné vers la lumière. */
    fun Atelier.ombreInterne(forme: Shape, dx: Double, dy: Double, sigma: Double, teinte: String, force: Double) {
        val m = masque(forme); val s = FairePartOutils.flouGaussien(masque(forme, dx, dy), N, N, sigma * K); val tc = FairePartOutils.rvb(teinte)
        for (i in 0 until N * N) { val a = m[i] * (1 - s[i]) * force.toFloat(); if (a > 0.0005f) for (k in 0..2) t.p[3 * i + k] *= 1 - a * (1 - tc[k]) }
    }
    /** Voile aux bords adoucis (σ en u), en mode normal ou produit. */
    fun Atelier.voile(forme: Shape, teinte: String, opacite: Double, sigma: Double, mode: Mode = Mode.NORMAL) {
        val m = flou(masque(forme), sigma * K); val tc = FairePartOutils.rvb(teinte)
        for (i in 0 until N * N) {
            val a = m[i] * opacite.toFloat(); if (a <= 0.0005f) continue
            for (k in 0..2) t.p[3 * i + k] = if (mode == Mode.NORMAL) t.p[3 * i + k] * (1 - a) + tc[k] * a else t.p[3 * i + k] * (1 - a + tc[k] * a)
        }
    }
    /** Calque Java2D dont l'opacité est multipliée par un masque (1 = visible) : sert à effacer les traits près de la colombe. */
    fun Atelier.calqueMasque(attenuation: FloatArray, mode: Mode = Mode.NORMAL, opacite: Double = 1.0, dessin: (Graphics2D) -> Unit) {
        val im = BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB); val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.scale(K, K); dessin(g); g.dispose()
        val px = (im.raster.dataBuffer as java.awt.image.DataBufferInt).data
        IntStream.range(0, N).parallel().forEach { j ->
            for (i in 0 until N) {
                val idx = j * N + i; val v = px[idx]; val a = ((v ushr 24) and 255) / 255f * opacite.toFloat() * attenuation[idx]; if (a <= 0f) continue
                val o = 3 * idx; val s = floatArrayOf(((v shr 16) and 255) / 255f, ((v shr 8) and 255) / 255f, (v and 255) / 255f)
                for (k in 0..2) t.p[o + k] = if (mode == Mode.NORMAL) t.p[o + k] * (1 - a) + s[k] * a else t.p[o + k] * (1 - a + s[k] * a)
            }
        }
    }

    /** Zone de respiration autour de la colombe : 0 sur la colombe et jusqu'à ~6 u autour, 1 au-delà de ~22 u. */
    val respiration: FloatArray by lazy {
        val t = FairePartOutils.Toile(N, N, floatArrayOf(0f, 0f, 0f))
        FairePartRendu.poserColombe(t, 0, 0, true, 1.45, 0.0, "#DCCBC9", 3.0)
        val m = FloatArray(N * N) { if (t.p[3 * it] + t.p[3 * it + 1] + t.p[3 * it + 2] > 0.03f) 1f else 0f }
        val f = flou(m, 9.0 * K)
        FloatArray(N * N) { (1 - lisse(f[it].toDouble(), 0.04, 0.22)).toFloat() }
    }

    // ------------------------------------------------------------------ motif central (identique partout)
    /**
     * Le cercle est repris pixel pour pixel du finaliste correspondant (F1-A en finition FS, H11-A1 en finition HS) :
     * même verre, même nacre, même lumière, même plomb de contour. On copie le disque et son plomb, avec un fondu
     * de 0,3 u à l'extérieur du plomb pour qu'il se pose proprement sur le nouveau fond.
     */
    private val sources = mutableMapOf<String, FairePartOutils.Toile>()
    private fun source(ce: Cercle) = sources.getOrPut(if (ce.code == "F1") "F1" else "H11") {
        val code = if (ce.code == "F1") "F1-A" else "H11-A1"; val rec = FairePartRecettes.recette(code)
        val fin = FairePartFinale.ajustements(rec.architecture).first { it.finition.code == (if (ce.code == "F1") "FS" else "HS") }.finition
        FairePartRendu.travailSansColombe(rec, fin)
    }
    fun poserCercle(a: Atelier, ce: Cercle) {
        if (ce.code != "F1" && ce.code != "H11") { poserCercleReduit(a, ce); return }
        val src = source(ce); require(src.l == N) { "Toile du finaliste de ${src.l} px au lieu de $N" }
        val r0 = ce.r + 0.45; val r1 = ce.r + 0.75
        IntStream.range(0, N).parallel().forEach { j ->
            val y = (j + 0.5) / K
            for (i in 0 until N) {
                val x = (i + 0.5) / K; val d = hypot(x - ce.x, y - ce.y); if (d > r1) continue
                val w = (1 - lisse(d, r0, r1)).toFloat(); val o = 3 * (j * N + i)
                for (k in 0..2) a.t.p[o + k] = a.t.p[o + k] * (1 - w) + src.p[o + k] * w
            }
        }
    }
    /** Disque intermédiaire : le cercle de H11-A1 réduit (interpolation bilinéaire sur la toile de travail, 4 px par u). */
    private fun poserCercleReduit(a: Atelier, ce: Cercle) {
        val h = CERCLES[1]; val src = source(h); val e = h.r / ce.r; val q = ce.r / h.r
        val r0 = ce.r + 0.45 * q; val r1 = ce.r + 0.75 * q
        IntStream.range(0, N).parallel().forEach { j ->
            val y = (j + 0.5) / K
            for (i in 0 until N) {
                val x = (i + 0.5) / K; val d = hypot(x - ce.x, y - ce.y); if (d > r1) continue
                val sx = ((h.x + (x - ce.x) * e) * K - 0.5).coerceIn(0.0, N - 1.001); val sy = ((h.y + (y - ce.y) * e) * K - 0.5).coerceIn(0.0, N - 1.001)
                val i0 = sx.toInt(); val j0 = sy.toInt(); val fx = (sx - i0).toFloat(); val fy = (sy - j0).toFloat()
                val w = (1 - lisse(d, r0, r1)).toFloat(); val o = 3 * (j * N + i)
                for (k in 0..2) {
                    val v = (src.p[3 * (j0 * N + i0) + k] * (1 - fx) + src.p[3 * (j0 * N + i0 + 1) + k] * fx) * (1 - fy) +
                            (src.p[3 * ((j0 + 1) * N + i0) + k] * (1 - fx) + src.p[3 * ((j0 + 1) * N + i0 + 1) + k] * fx) * fy
                    a.t.p[o + k] = a.t.p[o + k] * (1 - w) + v * w
                }
            }
        }
    }
    fun halo(a: Atelier, ce: Cercle, portee: Double, force: Double) = a.calque { g ->
        g.paint = radial(ce.x, ce.y, ce.r * portee, 0.0 to c(T.IVOIRE, force), (1 / portee) to c(T.IVOIRE, force), (0.5 + 0.5 / portee) to c(T.IVOIRE, force * 0.3), 1.0 to c(T.IVOIRE, 0.0))
        g.fill(disque(ce.x, ce.y, ce.r * portee))
    }
    // ------------------------------------------------------------------ masses courbes (assise en bas à gauche, pilier à droite)
    enum class Style { FRANC, VELOURS }
    /** Strates, de la plus grande (la plus proche du plan avant) à la plus profonde. */
    private val ASSISE = listOf(
        doubleArrayOf(-60.0, 430.0, 40.0, 452.0, 132.0, 494.0, 214.0, 552.0, 282.0, 624.0, 318.0, 700.0, -60.0, 700.0),
        doubleArrayOf(-60.0, 520.0, 36.0, 536.0, 116.0, 572.0, 180.0, 630.0, 214.0, 700.0, -60.0, 700.0),
        doubleArrayOf(-60.0, 596.0, 30.0, 606.0, 88.0, 640.0, 116.0, 700.0, -60.0, 700.0))
    private val PILIER = listOf(
        doubleArrayOf(528.0, -60.0, 540.0, 40.0, 566.0, 150.0, 590.0, 262.0, 574.0, 380.0, 548.0, 486.0, 536.0, 590.0, 552.0, 700.0, 700.0, 700.0, 700.0, -60.0),
        doubleArrayOf(604.0, -60.0, 610.0, 60.0, 628.0, 170.0, 646.0, 290.0, 634.0, 410.0, 616.0, 520.0, 612.0, 620.0, 626.0, 700.0, 700.0, 700.0, 700.0, -60.0))
    /** Teintes des strates : (claire, profonde), de la plus grande à la plus profonde. */
    private val TEINTES_STRATES = with(T) { listOf(POUDRE_SOUTENU to ROSE_ANCIEN, ROSE_ANCIEN to BOIS_DE_ROSE, ROSE_ANCIEN_PROFOND to BOIS_DE_ROSE_PROFOND) }

    /**
     * Masses courbes étagées. La lumière vient du disque : chaque strate est claire du côté du disque et s'approfondit
     * vers l'angle (dégradé radial centré sur le disque). FRANC : dégradé modéré, ombres de papier nettes.
     * VELOURS : dégradé plus ample, ombres larges et fondues.
     */
    fun massesCourbes(a: Atelier, ce: Cercle, style: Style, pilier: Boolean = true) {
        val sig = if (style == Style.FRANC) 2.6 else 7.0; val force = if (style == Style.FRANC) 0.24 else 0.3
        for (groupe in listOfNotNull(ASSISE, if (pilier) PILIER else null)) for ((k, pts) in groupe.withIndex()) {
            val forme = ferme(*pts); val (clair, profond) = TEINTES_STRATES[k]
            val d0 = if (groupe === ASSISE) 250.0 + 60 * k else 280.0 + 60 * k
            a.calque { g ->
                g.paint = if (style == Style.VELOURS)
                    radial(ce.x, ce.y, d0 + 300, 0.0 to c(clair), (d0 / (d0 + 300)) to c(clair), 1.0 to c(profond))
                else radial(ce.x, ce.y, d0 + 420, 0.0 to c(clair), (d0 / (d0 + 420)) to c(clair), 1.0 to c(profond))
                g.fill(forme)
            }
            // ombre portée par le plan qui recouvre la strate, le long du bord tourné vers le disque
            val dx = (if (groupe === ASSISE) -1.0 else 1.0) * 1.4; val dy = if (groupe === ASSISE) 2.2 else 0.6
            a.ombreInterne(forme, dx, dy, sig, T.BOIS_DE_ROSE_PROFOND, force)
        }
    }

    // ================================================================== A — Architecture organique
    /** A1 — le plan découpé, retravaillé : chaque zone a son dégradé, et une deuxième découpe ajoute un plan plus profond. */
    private fun A1(a: Atelier, ce: Cercle) = A1g(a, ce, ce)
    /** A1 avec un cercle `ce` et des découpes calculées pour le cercle `geo` (par défaut le même). */
    fun A1g(a: Atelier, ce: Cercle, geo: Cercle, rayons: Boolean = false) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE, 80.0, 0.0, 520.0, 624.0)
        halo(a, ce, 3.2, 0.45)                                                      // le plan avant s'éclaire autour du disque
        val ra = max(geo.r + 188, 300.0)
        fun decoupe(r0: Double, ph: Double) = Path2D.Double().apply {
            val n = 600; val a0 = -1.25; val a1 = 2.75
            for (k in 0..n) { val th = a0 + (a1 - a0) * k / n; val r = r0 * (1 + 0.035 * sin(2 * th + ph) + 0.02 * sin(3 * th + 2.0))
                if (k == 0) moveTo(geo.x + r * cos(th), geo.y + r * sin(th)) else lineTo(geo.x + r * cos(th), geo.y + r * sin(th)) }
            lineTo(-60.0, 700.0); lineTo(700.0, 700.0); lineTo(700.0, -60.0); closePath()
        }
        val masse = decoupe(ra, 0.8); val fondMasse = decoupe(ra + 74, 1.6)
        val coin = ferme(-60.0, -60.0, 150.0, -60.0, 118.0, 24.0, 52.0, 70.0, -60.0, 92.0)
        a.calque { g ->
            g.paint = radial(geo.x, geo.y, ra + 380, 0.0 to c(POUDRE_SOUTENU), (ra / (ra + 380)) to c(POUDRE_SOUTENU), 1.0 to c(ROSE_ANCIEN)); g.fill(masse)
            g.paint = degrade(0.0, 0.0, 120.0, 80.0, 0.0 to CHAMPAGNE_ROSE, 1.0 to CHAMPAGNE_ROSE_CLAIR); g.fill(coin)
        }
        a.ombreInterne(masse, 1.6, 2.4, 3.0, BOIS_DE_ROSE, 0.22)
        a.calque { g -> g.paint = radial(geo.x, geo.y, ra + 420, 0.0 to c(ROSE_ANCIEN), ((ra + 74) / (ra + 420)) to c(ROSE_ANCIEN), 1.0 to c(BOIS_DE_ROSE)); g.fill(fondMasse) }
        a.ombreInterne(fondMasse, 1.6, 2.4, 3.0, BOIS_DE_ROSE_PROFOND, 0.24); a.ombreInterne(coin, 1.6, 2.4, 3.0, BOIS_DE_ROSE, 0.16)
        if (rayons) rayonsDeLumiere(a, ce, limite = masse)
        poserCercle(a, ce)
    }

    /** A2 — masses courbes franches : assise étagée en bas à gauche, pilier étagé à droite, ombres de papier nettes. */
    private fun A2(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE, 80.0, 0.0, 520.0, 624.0)
        massesCourbes(a, ce, Style.FRANC)
        poserCercle(a, ce)
    }

    // ================================================================== B — Matière et lumière
    /** B1 — satin : une grande feuille satinée traverse le bas, avec un reflet le long de son bord ; voile champagne rosé ; halo. */
    private fun B1(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE, 0.0, 0.0, 0.0, 624.0)
        a.voile(ferme(-60.0, -60.0, 260.0, -60.0, 180.0, 40.0, 60.0, 120.0, -60.0, 160.0), CHAMPAGNE_ROSE_CLAIR, 0.75, 4.0)
        val feuille = ferme(-60.0, 520.0, 90.0, 506.0, 240.0, 534.0, 380.0, 528.0, 520.0, 470.0, 640.0, 404.0, 700.0, 400.0, 700.0, 700.0, -60.0, 700.0)
        val feuille2 = ferme(-60.0, 600.0, 120.0, 590.0, 300.0, 618.0, 470.0, 600.0, 620.0, 540.0, 700.0, 520.0, 700.0, 700.0, -60.0, 700.0)
        a.calque { g -> g.paint = degrade(0.0, 470.0, 200.0, 700.0, 0.0 to POUDRE_SOUTENU, 1.0 to ROSE_ANCIEN); g.fill(feuille) }
        a.ombreInterne(feuille, 0.0, 3.0, 6.0, BOIS_DE_ROSE, 0.2)
        a.voile(ruban(doubleArrayOf(-40.0, 536.0, 90.0, 522.0, 240.0, 550.0, 380.0, 544.0, 520.0, 486.0, 664.0, 412.0), { t -> 10 * kotlin.math.sin(PI * t) }), IVOIRE, 0.4, 4.0)
        a.calque { g -> g.paint = degrade(0.0, 560.0, 300.0, 700.0, 0.0 to ROSE_ANCIEN, 1.0 to ROSE_ANCIEN_PROFOND); g.fill(feuille2) }
        a.ombreInterne(feuille2, 0.0, 3.0, 6.0, BOIS_DE_ROSE_PROFOND, 0.2)
        a.voile(ruban(doubleArrayOf(-40.0, 614.0, 120.0, 604.0, 300.0, 632.0, 470.0, 614.0, 664.0, 530.0), { t -> 7 * kotlin.math.sin(PI * t) }), IVOIRE, 0.3, 3.0)
        halo(a, ce, 2.6, 0.6); poserCercle(a, ce)
    }

    /** B2 — velours : les masses courbes de A2 traitées en dégradés veloutés, avec un fond plus profond aux angles. */
    private fun B2(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE, POUDRE_SOUTENU, 100.0, 0.0, 520.0, 624.0)
        a.voile(ferme(460.0, -60.0, 700.0, -60.0, 700.0, 260.0, 600.0, 170.0), ROSE_ANCIEN_PROFOND, 0.25, 26.0, Mode.PRODUIT)
        halo(a, ce, 2.4, 0.6)
        massesCourbes(a, ce, Style.VELOURS)
        a.voile(anneau(ce.x, ce.y, ce.r - 1.0, ce.r + 9.0, -PI, PI), ROSE_ANCIEN_PROFOND, 0.22, 4.0, Mode.PRODUIT)   // léger creux autour du cercle
        poserCercle(a, ce)
    }

    // ================================================================== C — Ondulations topographiques
    /** Courbes de niveau autour du cercle : rayon de base + ondulation qui croît avec la distance ; centre qui dérive. */
    private fun niveaux(ce: Cercle, n: Int, pas0: Double, croissance: Double, derive: Double, graine: Int): List<Path2D.Double> {
        val l = mutableListOf<Path2D.Double>(); var r = ce.r + 16.0; var pas = pas0
        for (k in 0 until n) {
            val rr = r; val amp = 3.0 + 0.13 * (rr - ce.r); val dx = derive * k * 0.8; val dy = derive * k * 0.55
            l += cercleLibre(ce.x + dx, ce.y + dy, { th -> rr + amp * ondulation(th, 3 + k % 2, graine + k / 3) + 0.45 * amp * ondulation(th + 1.3, 6, graine + 50 + k / 2) })
            pas *= croissance; r += pas
        }
        return l
    }
    /** Fond commun aux propositions C : clair autour du disque, plus profond vers les angles. */
    private fun fondProfond(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE_SOUTENU, 120.0, 60.0, 560.0, 640.0)
        a.voile(ferme(-60.0, 420.0, 120.0, 520.0, 220.0, 700.0, -60.0, 700.0), ROSE_ANCIEN, 0.35, 40.0, Mode.PRODUIT)
        a.voile(ferme(700.0, 300.0, 560.0, 520.0, 480.0, 700.0, 700.0, 700.0), ROSE_ANCIEN, 0.3, 40.0, Mode.PRODUIT)
        halo(a, ce, 2.8, 0.6)
    }
    /** C1 — courbes de niveau fines sur un fond en dégradé ; bandes à peine teintées, de plus en plus soutenues en s'éloignant. */
    private fun C1(a: Atelier, ce: Cercle) = with(T) {
        fondProfond(a, ce)
        val l = niveaux(ce, 9, 15.0, 1.22, 2.0, 7)
        a.calque(Mode.PRODUIT, 1.0) { g ->
            for (k in 1 until l.size - 1 step 2) { val ar = Area(l[k + 1]); ar.subtract(Area(l[k])); g.color = c(POUDRE_SOUTENU, 0.025 + 0.012 * k); g.fill(ar) }
        }
        a.calqueMasque(respiration) { g -> for ((k, p) in l.withIndex()) { g.color = c(ROSE_ANCIEN_PROFOND, 0.45 + 0.03 * k); g.stroke = trait(0.6); g.draw(p) } }
        poserCercle(a, ce)
    }
    /** C2 — onde dans l'angle : quelques courbes seulement, venues de l'angle bas droit, bandes qui s'approfondissent vers l'angle ; un écho en haut à gauche. */
    private fun C2(a: Atelier, ce: Cercle) = with(T) {
        fondProfond(a, ce)
        fun onde(x: Double, y: Double, rayons: List<Double>, graine: Int) = rayons.mapIndexed { k, r ->
            cercleLibre(x, y, { th -> r + (5.0 + 0.05 * r) * ondulation(th, 4, graine + k) }) }
        val bas = onde(700.0, 712.0, listOf(118.0, 168.0, 212.0, 252.0, 288.0, 320.0), 31)
        val haut = onde(-46.0, -40.0, listOf(96.0, 132.0, 162.0), 61)
        a.calque(Mode.PRODUIT, 1.0) { g ->
            for (p in bas) { g.color = c(ROSE_ANCIEN, 0.14); g.fill(p) }                // disques emboîtés : plus profond vers l'angle
            for (p in haut) { g.color = c(POUDRE_SOUTENU, 0.16); g.fill(p) }
        }
        a.calqueMasque(respiration) { g ->
            for ((k, p) in bas.withIndex()) { g.color = c(BOIS_DE_ROSE, 0.55 + 0.05 * (bas.size - k)); g.stroke = trait(if (k % 2 == 0) 1.0 else 0.6); g.draw(p) }
            for (p in haut) { g.color = c(ROSE_ANCIEN_PROFOND, 0.6); g.stroke = trait(0.6); g.draw(p) }
        }
        poserCercle(a, ce)
    }

    // ================================================================== D — Médaillon solaire contemporain
    private fun massesAngles(a: Atelier) = with(T) {
        val bas = ferme(-60.0, 470.0, 50.0, 492.0, 140.0, 548.0, 196.0, 640.0, 210.0, 700.0, -60.0, 700.0)
        val haut = ferme(486.0, -60.0, 700.0, -60.0, 700.0, 190.0, 646.0, 150.0, 574.0, 96.0, 516.0, 34.0)
        a.calque { g ->
            g.paint = degrade(0.0, 480.0, 160.0, 680.0, 0.0 to ROSE_ANCIEN, 1.0 to ROSE_ANCIEN_PROFOND); g.fill(bas)
            g.paint = degrade(520.0, 0.0, 680.0, 160.0, 0.0 to POUDRE_SOUTENU, 1.0 to ROSE_ANCIEN); g.fill(haut)
        }
        a.ombreInterne(bas, 1.6, 2.4, 3.0, BOIS_DE_ROSE_PROFOND, 0.2); a.ombreInterne(haut, 1.6, 2.4, 3.0, BOIS_DE_ROSE_PROFOND, 0.18)
    }
    /** D1 — soleil épuré : halo central plus prononcé, anneau fin, deux arcs décalés plus présents, deux masses d'angle, un point framboise. */
    private fun D1(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE_SOUTENU, 80.0, 0.0, 560.0, 640.0)
        a.voile(ferme(700.0, 300.0, 560.0, 520.0, 480.0, 700.0, 700.0, 700.0), ROSE_ANCIEN, 0.28, 40.0, Mode.PRODUIT)
        massesAngles(a); halo(a, ce, 2.8, 0.75)
        val r1 = ce.r + 16; val r2 = ce.r + 38; val r3 = ce.r + 76
        a.calqueMasque(respiration) { g ->
            g.color = c(ROSE_ANCIEN_PROFOND, 0.7); g.stroke = trait(0.8); g.draw(disque(ce.x, ce.y, r1))
            g.color = c(BOIS_DE_ROSE, 0.85); g.stroke = trait(1.4); g.draw(cercleLibre(ce.x + 5, ce.y - 4, { r2 }, -PI * 1.1, PI * 0.25))
            g.color = c(BOIS_DE_ROSE, 0.7); g.stroke = trait(1.0); g.draw(cercleLibre(ce.x + 12, ce.y - 9, { r3 }, -PI * 0.95, PI * 0.1))
            g.color = c(FRAMBOISE); val th = -0.7; g.fill(disque(ce.x + 5 + r2 * cos(th), ce.y - 4 + r2 * sin(th), 4.2))
        }
        poserCercle(a, ce)
    }
    /** D2 — gloire : halo, rayons de lumière à peine visibles autour du disque, masses courbes étagées plus présentes. */
    /**
     * Les rayons de lumière de D2 : 36 faisceaux ivoire très fins, de même direction, largeur et longueur que dans D2.
     * Avec une `limite` (le plan rose découpé), chaque rayon s'arrête `marge` u avant la découpe et s'éteint
     * progressivement jusqu'à sa pointe (dégradé propre à chaque rayon).
     */
    fun rayonsDeLumiere(a: Atelier, ce: Cercle, limite: Shape? = null, marge: Double = 14.0) = with(T) {
        a.calqueMasque(respiration) { g ->
            val n = 36; val r0 = ce.r + 14
            for (k in 0 until n) {
                val th = -PI + 2 * PI * k / n + 0.04 * sin(k * 2.3); val l = 0.5 + 0.5 * hache(k, 3, 9); val w = 0.010 + 0.012 * hache(k, 5, 9)
                var long = 200 * l
                if (limite != null) {                                   // distance jusqu'à la découpe, le long du rayon
                    var t = 0.0; while (t < long + marge && !limite.contains(ce.x + (r0 + t) * cos(th), ce.y + (r0 + t) * sin(th))) t += 0.5
                    long = min(long, t - marge)
                }
                if (long < 12) continue
                val x0 = ce.x + r0 * cos(th); val y0 = ce.y + r0 * sin(th); val x1 = ce.x + (r0 + long) * cos(th); val y1 = ce.y + (r0 + long) * sin(th)
                g.paint = if (limite != null) java.awt.GradientPaint(x0.toFloat(), y0.toFloat(), c(IVOIRE, 0.55), x1.toFloat(), y1.toFloat(), c(IVOIRE, 0.0))
                else { val portee = ce.r + 230; radial(ce.x, ce.y, portee, 0.0 to c(IVOIRE, 0.55), (ce.r / portee) to c(IVOIRE, 0.55), 1.0 to c(IVOIRE, 0.0)) }
                val p = Path2D.Double(); p.moveTo(ce.x + r0 * cos(th - w), ce.y + r0 * sin(th - w)); p.lineTo(x1, y1)
                p.lineTo(ce.x + r0 * cos(th + w), ce.y + r0 * sin(th + w)); p.closePath(); g.fill(p)
            }
        }
    }
    private fun D2(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE, 80.0, 0.0, 520.0, 624.0)
        massesCourbes(a, ce, Style.FRANC)
        halo(a, ce, 2.6, 0.55)
        a.calqueMasque(respiration) { g ->
            val portee = ce.r + 230; g.paint = radial(ce.x, ce.y, portee, 0.0 to c(IVOIRE, 0.55), (ce.r / portee) to c(IVOIRE, 0.55), 1.0 to c(IVOIRE, 0.0))
            val n = 36
            for (k in 0 until n) {
                val th = -PI + 2 * PI * k / n + 0.04 * sin(k * 2.3); val l = 0.5 + 0.5 * hache(k, 3, 9); val w = 0.010 + 0.012 * hache(k, 5, 9)
                val p = Path2D.Double(); p.moveTo(ce.x + (ce.r + 14) * cos(th - w), ce.y + (ce.r + 14) * sin(th - w))
                p.lineTo(ce.x + (ce.r + 14 + 200 * l) * cos(th), ce.y + (ce.r + 14 + 200 * l) * sin(th))
                p.lineTo(ce.x + (ce.r + 14) * cos(th + w), ce.y + (ce.r + 14) * sin(th + w)); p.closePath(); g.fill(p)
            }
        }
        poserCercle(a, ce)
    }

    data class Proposition(val code: String, val famille: String, val titre: String, val dessin: (Atelier, Cercle) -> Unit, val intention: String)
    val PROPOSITIONS = listOf(
        Proposition("A1", "Architecture organique", "Le plan découpé", ::A1, "Le fond est un plan de papier découpé selon une grande courbe qui répond au cercle. Le plan avant s'éclaire autour du disque ; derrière, deux plans de plus en plus profonds, chacun clair le long de sa découpe et plus sombre vers l'angle ; une pièce champagne rosé dans l'angle."),
        Proposition("A2", "Architecture organique", "Masses courbes", ::A2, "Une assise étagée en trois strates en bas à gauche et un pilier en deux strates à droite, découpés comme du papier, avec des ombres nettes. La lumière vient du disque : chaque strate s'approfondit vers l'angle."),
        Proposition("B1", "Matière et lumière", "Satin", ::B1, "Deux grandes feuilles satinées traversent le bas de la carte, chacune avec un reflet ivoire le long de son bord ; un voile champagne rosé en haut à gauche ; le cercle baigne dans un halo."),
        Proposition("B2", "Matière et lumière", "Velours", ::B2, "Les masses courbes de A2 traitées en velours : dégradés plus amples, ombres larges et fondues, fond plus profond aux angles ; le cercle émerge d'un léger creux, entouré de lumière."),
        Proposition("C1", "Ondulations topographiques", "Courbes de niveau", ::C1, "Neuf courbes fines autour du disque, sur un fond clair au centre et plus profond vers les angles ; entre certaines courbes, des bandes à peine teintées, de plus en plus soutenues en s'éloignant."),
        Proposition("C2", "Ondulations topographiques", "Onde", ::C2, "Quelques courbes seulement, venues de l'angle bas droit comme une onde qui s'éloigne, avec des bandes qui s'approfondissent vers l'angle ; un écho de trois courbes en haut à gauche ; le centre reste libre."),
        Proposition("D1", "Médaillon solaire contemporain", "Soleil épuré", ::D1, "Halo central plus prononcé sur un fond qui s'approfondit vers les bords ; un anneau fin et deux arcs décalés plus présents ; deux masses dans les angles ; un point framboise sur l'arc."),
        Proposition("D2", "Médaillon solaire contemporain", "Gloire", ::D2, "Rayons de lumière à peine visibles autour du disque, halo, et les masses courbes étagées de A2 ; plus de couronne ni d'anneaux au-dessus du disque."),
    )

    // ================================================================== AFFINAGE (20 décembre) — six propositions P1 à P6
    /** Nuance intermédiaire entre rose poudré soutenu et rose ancien (« troisième nuance » du brief). */
    const val ENTRE_DEUX = "#E8BBBE"

    /** Découpe : courbe autour de (ox, oy), de rayon r0 modulé, qui sort de la carte des deux côtés ; la zone au-delà est fermée par les angles. */
    private fun decoupe(ox: Double, oy: Double, r0: Double, a2: Double, a3: Double, ph: Double, a0: Double = -1.3, a1: Double = 2.8) = Path2D.Double().apply {
        val n = 700
        for (k in 0..n) { val th = a0 + (a1 - a0) * k / n; val r = r0 * (1 + a2 * sin(2 * th + ph) + a3 * sin(3 * th + 2.0 + ph))
            if (k == 0) moveTo(ox + r * cos(th), oy + r * sin(th)) else lineTo(ox + r * cos(th), oy + r * sin(th)) }
        lineTo(-60.0, 700.0); lineTo(700.0, 700.0); lineTo(700.0, -60.0); closePath()
    }
    /** Le bord seul d'une découpe, entre deux angles (pour les filets). */
    private fun bordDecoupe(ox: Double, oy: Double, r0: Double, a2: Double, a3: Double, ph: Double, a0: Double, a1: Double): DoubleArray {
        val n = 24; val v = DoubleArray(2 * (n + 1))
        for (k in 0..n) { val th = a0 + (a1 - a0) * k / n; val r = r0 * (1 + a2 * sin(2 * th + ph) + a3 * sin(3 * th + 2.0 + ph)); v[2 * k] = ox + r * cos(th); v[2 * k + 1] = oy + r * sin(th) }
        return v
    }
    /** Les deux plans de A1 : le premier concentrique au disque, le second décentré vers le bas à droite (bande en croissant, jamais concentrique). */
    private class Plans(val ra: Double, val premier: Path2D.Double, val second: Path2D.Double, val ox: Double, val oy: Double, val r2: Double)
    private fun plans(ce: Cercle): Plans {
        val ra = max(ce.r + 188, 300.0); val ox = ce.x + 40; val oy = ce.y + 32; val r2 = ra + 38
        return Plans(ra, decoupe(ce.x, ce.y, ra, 0.05, 0.03, 0.8), decoupe(ox, oy, r2, 0.04, 0.025, 1.9), ox, oy, r2)
    }
    private fun poserPlans(a: Atelier, ce: Cercle, p: Plans, avecCoin: Boolean = true) = with(T) {
        val coin = ferme(-60.0, -60.0, 168.0, -60.0, 132.0, 20.0, 60.0, 72.0, -60.0, 96.0)
        a.calque { g ->
            g.paint = radial(ce.x, ce.y, p.ra + 360, 0.0 to c(POUDRE_SOUTENU), (p.ra / (p.ra + 360)) to c(POUDRE_SOUTENU), 1.0 to c(ENTRE_DEUX)); g.fill(p.premier)
            if (avecCoin) { g.paint = degrade(0.0, 0.0, 130.0, 80.0, 0.0 to CHAMPAGNE_ROSE, 1.0 to CHAMPAGNE_ROSE_CLAIR); g.fill(coin) }
        }
        a.ombreInterne(p.premier, 1.6, 2.4, 3.0, BOIS_DE_ROSE, 0.22)
        a.calque { g -> g.paint = radial(p.ox, p.oy, p.r2 + 380, 0.0 to c(ENTRE_DEUX), (p.r2 / (p.r2 + 380)) to c(ENTRE_DEUX), 0.6 + 0.4 * p.r2 / (p.r2 + 380) to c(ROSE_ANCIEN), 1.0 to c(BOIS_DE_ROSE)); g.fill(p.second) }
        a.ombreInterne(p.second, 1.6, 2.4, 3.0, BOIS_DE_ROSE_PROFOND, 0.24)
        if (avecCoin) a.ombreInterne(coin, 1.6, 2.4, 3.0, BOIS_DE_ROSE, 0.16)
    }
    /** Filet ivoire effilé posé sur le bord du second plan, là où les deux plans se resserrent (côté gauche). */
    private fun filetIvoire(a: Atelier, p: Plans) = a.calque { g ->
        g.color = c(T.IVOIRE, 0.9)
        g.fill(ruban(bordDecoupe(p.ox, p.oy, p.r2, 0.04, 0.025, 1.9, 1.55, 2.55), { t -> 1.1 * sin(PI * t).let { it * it } }))
    }

    /** P1 — A1 perfectionné : courbes plus organiques, second plan décentré, nuance intermédiaire, filet ivoire. */
    private fun P1(a: Atelier, ce: Cercle) = P1g(a, ce, ce)
    /** P1 avec un cercle `ce` et des plans calculés pour le cercle `geo` (par défaut le même). */
    fun P1g(a: Atelier, ce: Cercle, geo: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE, 80.0, 0.0, 520.0, 624.0); halo(a, ce, 3.2, 0.45)
        val p = plans(geo); poserPlans(a, geo, p); filetIvoire(a, p); poserCercle(a, ce)
    }

    /** Courbes de niveau réglables : espacement croissant, irrégularité propre à chaque courbe. */
    private fun niveauxLibres(ce: Cercle, depart: Double, n: Int, pas0: Double, croissance: Double, graine: Int): List<Path2D.Double> {
        val l = mutableListOf<Path2D.Double>(); var r = ce.r + depart; var pas = pas0
        for (k in 0 until n) {
            val rr = r; val f = 0.6 + 0.8 * hache(k, 1, graine); val amp = (2.5 + 0.11 * (rr - ce.r)) * f
            val dx = 2.5 * k; val dy = 1.8 * k
            l += cercleLibre(ce.x + dx, ce.y + dy, { th -> rr + amp * ondulation(th, 3 + (k + graine) % 3, graine + k) + 0.4 * amp * ondulation(th + 2.1, 7, graine + 40 + k) })
            pas *= croissance; r += pas
        }
        return l
    }
    /** P2 — C1 perfectionné : sept courbes, resserrées près du disque, de plus en plus libres et légères en s'éloignant. */
    private fun P2(a: Atelier, ce: Cercle) = with(T) {
        fondProfond(a, ce)
        val l = niveauxLibres(ce, 14.0, 7, 12.0, 1.38, 11)
        a.calque(Mode.NORMAL, 0.3) { g -> val ar = Area(l[1]); ar.subtract(Area(l[0])); g.color = c(CHAMPAGNE_ROSE_CLAIR); g.fill(ar) }   // lueur chaude près du disque
        a.calque(Mode.PRODUIT, 1.0) { g -> for (k in listOf(3, 5)) { val ar = Area(l[k + 1]); ar.subtract(Area(l[k])); g.color = c(POUDRE_SOUTENU, 0.07 + 0.01 * k); g.fill(ar) } }
        a.calqueMasque(respiration) { g ->
            for ((k, p) in l.withIndex()) {
                g.color = c(if (k < 3) ROSE_ANCIEN_PROFOND else ROSE_ANCIEN, 0.78 - 0.06 * k)
                g.stroke = trait(listOf(0.75, 0.6, 0.7, 0.55, 0.65, 0.5, 0.55)[k]); g.draw(p)
            }
        }
        poserCercle(a, ce)
    }

    /**
     * Masse d'angle dont le bord est un arc concentrique au disque (légèrement modulé), qui répond aux anneaux ;
     * l'arc sort de la carte d'un côté, et de l'autre il s'infléchit en une courbe libre jusqu'au bord (fin).
     */
    private fun masseArc(ox: Double, oy: Double, r: Double, a0: Double, a1: Double, mod: Double, ph: Double,
                         c1: DoubleArray, c2: DoubleArray, fin: DoubleArray, coins: List<DoubleArray>): Path2D.Double {
        val p = Path2D.Double(); val n = 300
        for (k in 0..n) { val th = a0 + (a1 - a0) * k / n; val rr = r * (1 + mod * sin(3 * th + ph)); val x = ox + rr * cos(th); val y = oy + rr * sin(th)
            if (k == 0) p.moveTo(x, y) else p.lineTo(x, y) }
        p.curveTo(c1[0], c1[1], c2[0], c2[1], fin[0], fin[1]); for (q in coins) p.lineTo(q[0], q[1]); p.closePath(); return p
    }
    /** Anneaux solaires : un anneau fin complet, deux arcs décalés, un grand arc qui rejoint la courbure des masses. */
    private fun anneauxSolaires(a: Atelier, ce: Cercle, clip: Shape? = null, grand: Boolean = true) = with(T) {
        val r1 = ce.r + 16; val r2 = ce.r + 38; val r3 = ce.r + 72
        a.calqueMasque(respiration) { g ->
            if (clip != null) g.clip(clip)
            g.color = c(ROSE_ANCIEN_PROFOND, 0.72); g.stroke = trait(0.8); g.draw(disque(ce.x, ce.y, r1))
            g.color = c(BOIS_DE_ROSE, 0.85); g.stroke = trait(1.35); g.draw(cercleLibre(ce.x + 5, ce.y - 4, { r2 }, -PI * 1.1, PI * 0.25))
            g.color = c(BOIS_DE_ROSE, 0.7); g.stroke = trait(1.0); g.draw(cercleLibre(ce.x + 11, ce.y - 8, { r3 }, -PI * 0.95, PI * 0.12))
            if (grand) { g.color = c(ROSE_ANCIEN, 0.5); g.stroke = trait(0.7); g.draw(cercleLibre(ce.x, ce.y, { 268.0 }, PI * 0.38, PI * 1.12)); g.draw(cercleLibre(ce.x, ce.y, { 296.0 }, -PI * 0.47, PI * 0.02)) }
            g.color = c(FRAMBOISE); val th = -0.7; g.fill(disque(ce.x + 5 + r2 * cos(th), ce.y - 4 + r2 * sin(th), 4.2))
        }
    }
    /** Lumière douce derrière le cercle : halo large et liseré lumineux juste au-delà du bord. */
    private fun lumiere(a: Atelier, ce: Cercle) { halo(a, ce, 2.8, 0.75); a.voile(anneau(ce.x, ce.y, ce.r, ce.r + 12.0, -PI, PI), T.IVOIRE, 0.45, 5.0) }

    /** P3 — D1 perfectionné : lumière derrière le disque, anneaux, masses d'angle plus présentes dont les bords répondent aux anneaux. */
    private fun P3(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE_SOUTENU, 80.0, 0.0, 560.0, 640.0)
        // en bas à gauche : l'arc part du bord gauche, tourne sous la colombe, puis plonge vers le bas de la carte
        fun bas(r: Double, dx: Double, dy: Double, ph: Double, finX: Double): Path2D.Double {
            val ox = ce.x + dx; val oy = ce.y + dy; val th = 0.44 * PI; val x = ox + r * cos(th); val y = oy + r * sin(th)
            return masseArc(ox, oy, r, 1.08 * PI, th, 0.02, ph, doubleArrayOf(x + 0.30 * r * sin(th), y - 0.30 * r * cos(th)),
                doubleArrayOf(finX - 30, 620.0), doubleArrayOf(finX, 700.0), listOf(doubleArrayOf(-60.0, 700.0)))
        }
        val bas1 = bas(312.0, 0.0, 0.0, 0.4, 470.0); val bas2 = bas(362.0, 8.0, 12.0, 1.4, 400.0)
        // en haut à droite : l'arc part du haut de la carte, longe le disque puis s'échappe vers le bord droit
        val haut1 = run { val r = 338.0; val th = 0.04 * PI; val x = ce.x + r * cos(th); val y = ce.y + r * sin(th)
            masseArc(ce.x, ce.y, r, -0.56 * PI, th, 0.02, 2.2, doubleArrayOf(x - 0.25 * r * sin(th), y + 0.25 * r * cos(th)),
                doubleArrayOf(660.0, y + 70), doubleArrayOf(700.0, y + 76), listOf(doubleArrayOf(700.0, -60.0))) }
        a.calque { g ->
            g.paint = radial(ce.x, ce.y, 640.0, 0.0 to c(POUDRE_SOUTENU), 0.48 to c(POUDRE_SOUTENU), 1.0 to c(ROSE_ANCIEN)); g.fill(bas1)
            g.paint = radial(ce.x, ce.y, 640.0, 0.0 to c(POUDRE_SOUTENU), 0.52 to c(POUDRE_SOUTENU), 1.0 to c(ENTRE_DEUX)); g.fill(haut1)
        }
        a.ombreInterne(bas1, -1.4, 2.2, 3.0, BOIS_DE_ROSE_PROFOND, 0.22); a.ombreInterne(haut1, 1.4, -0.6, 3.0, BOIS_DE_ROSE_PROFOND, 0.2)
        a.calque { g -> g.paint = radial(ce.x, ce.y, 700.0, 0.0 to c(ROSE_ANCIEN), 0.55 to c(ROSE_ANCIEN), 1.0 to c(BOIS_DE_ROSE)); g.fill(bas2) }
        a.ombreInterne(bas2, -1.4, 2.2, 3.0, BOIS_DE_ROSE_PROFOND, 0.24)
        lumiere(a, ce); anneauxSolaires(a, ce); poserCercle(a, ce)
    }

    /** P4 — A1 + D1 : les plans découpés d'A1, la lumière et les anneaux de D1, gravés sur le plan avant et arrêtés par la découpe. */
    private fun P4(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE, 80.0, 0.0, 520.0, 624.0)
        val p = plans(ce); poserPlans(a, ce, p, avecCoin = false)
        val avant = Area(java.awt.geom.Rectangle2D.Double(-60.0, -60.0, 760.0, 760.0)); avant.subtract(Area(p.premier))
        lumiere(a, ce); anneauxSolaires(a, ce, clip = avant, grand = false)
        a.calqueMasque(respiration) { g -> g.clip(avant); g.color = c(ROSE_ANCIEN, 0.5); g.stroke = trait(0.7); g.draw(cercleLibre(ce.x + 16, ce.y - 11, { ce.r + 118 }, -PI * 0.9, PI * 0.5)) }
        filetIvoire(a, p); poserCercle(a, ce)
    }

    /** P5 — C1 + D1 : courbes organiques au loin, deux anneaux solaires nets près du disque, lumière ; la plus poétique. */
    private fun P5(a: Atelier, ce: Cercle) = with(T) {
        fondProfond(a, ce); lumiere(a, ce)
        val l = niveauxLibres(ce, 64.0, 5, 22.0, 1.3, 23)
        a.calque(Mode.PRODUIT, 1.0) { g -> for (k in listOf(1, 3)) { val ar = Area(l[k + 1]); ar.subtract(Area(l[k])); g.color = c(POUDRE_SOUTENU, 0.08); g.fill(ar) } }
        a.calqueMasque(respiration) { g ->
            for ((k, p) in l.withIndex()) { g.color = c(ROSE_ANCIEN, 0.6 - 0.06 * k); g.stroke = trait(0.6); g.draw(p) }
            g.color = c(ROSE_ANCIEN_PROFOND, 0.75); g.stroke = trait(0.8); g.draw(disque(ce.x, ce.y, ce.r + 16))
            g.color = c(BOIS_DE_ROSE, 0.85); g.stroke = trait(1.3); g.draw(cercleLibre(ce.x + 5, ce.y - 4, { ce.r + 36 }, -PI * 1.1, PI * 0.25))
        }
        poserCercle(a, ce)
    }

    /** P6 — A1 + C1 : les grandes masses d'A1, avec des courbes de niveau fines gravées seulement dans les plans profonds. */
    private fun P6(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE, 80.0, 0.0, 520.0, 624.0); halo(a, ce, 3.2, 0.45)
        val p = plans(ce); poserPlans(a, ce, p)
        val coin = ferme(-60.0, -60.0, 168.0, -60.0, 132.0, 20.0, 60.0, 72.0, -60.0, 96.0)
        a.calque { g ->
            val clip1 = Area(p.premier); clip1.subtract(Area(p.second)); g.clip(clip1)
            g.color = c(ROSE_ANCIEN, 0.55); g.stroke = trait(0.55)
            for ((k, d) in listOf(12.0, 26.0).withIndex()) g.draw(cercleLibre(ce.x, ce.y, { th -> (p.ra + d) * (1 + 0.05 * sin(2 * th + 0.8) + 0.03 * sin(3 * th + 2.8)) + (3.0 + 2 * k) * ondulation(th, 4, 70 + k) }))
            g.clip = null; g.clip(p.second)
            for ((k, d) in listOf(14.0, 30.0, 50.0, 76.0, 108.0, 146.0).withIndex()) {
                g.color = c(BOIS_DE_ROSE, 0.55 - 0.04 * k); g.stroke = trait(if (k % 2 == 0) 0.7 else 0.5)
                g.draw(cercleLibre(p.ox, p.oy, { th -> (p.r2 + d) * (1 + 0.04 * sin(2 * th + 1.9) + 0.025 * sin(3 * th + 3.9)) + (3.0 + 1.5 * k) * ondulation(th, 4, 80 + k) }))
            }
            g.clip = null; g.clip(coin); g.color = c(ROSE_ANCIEN, 0.5); g.stroke = trait(0.5)
            for (d in listOf(-14.0, -30.0)) g.draw(ouvert(-60.0, 96.0 + d, 60.0, 72.0 + d, 132.0, 20.0 + d, 168.0, -60.0 + d))
        }
        filetIvoire(a, p); poserCercle(a, ce)
    }

    // ================================================================== SÉLECTION (20 décembre, après l'avis de Laetitia)
    /** Fond et masses de P3, sans les arcs. */
    private fun fondP3(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE_SOUTENU, 80.0, 0.0, 560.0, 640.0)
        fun bas(r: Double, dx: Double, dy: Double, ph: Double, finX: Double): Path2D.Double {
            val ox = ce.x + dx; val oy = ce.y + dy; val th = 0.44 * PI; val x = ox + r * cos(th); val y = oy + r * sin(th)
            return masseArc(ox, oy, r, 1.08 * PI, th, 0.02, ph, doubleArrayOf(x + 0.30 * r * sin(th), y - 0.30 * r * cos(th)),
                doubleArrayOf(finX - 30, 620.0), doubleArrayOf(finX, 700.0), listOf(doubleArrayOf(-60.0, 700.0)))
        }
        val bas1 = bas(312.0, 0.0, 0.0, 0.4, 470.0); val bas2 = bas(362.0, 8.0, 12.0, 1.4, 400.0)
        val haut1 = run { val r = 338.0; val th = 0.04 * PI; val x = ce.x + r * cos(th); val y = ce.y + r * sin(th)
            masseArc(ce.x, ce.y, r, -0.56 * PI, th, 0.02, 2.2, doubleArrayOf(x - 0.25 * r * sin(th), y + 0.25 * r * cos(th)),
                doubleArrayOf(660.0, y + 70), doubleArrayOf(700.0, y + 76), listOf(doubleArrayOf(700.0, -60.0))) }
        a.calque { g ->
            g.paint = radial(ce.x, ce.y, 640.0, 0.0 to c(POUDRE_SOUTENU), 0.48 to c(POUDRE_SOUTENU), 1.0 to c(ROSE_ANCIEN)); g.fill(bas1)
            g.paint = radial(ce.x, ce.y, 640.0, 0.0 to c(POUDRE_SOUTENU), 0.52 to c(POUDRE_SOUTENU), 1.0 to c(ENTRE_DEUX)); g.fill(haut1)
        }
        a.ombreInterne(bas1, -1.4, 2.2, 3.0, BOIS_DE_ROSE_PROFOND, 0.22); a.ombreInterne(haut1, 1.4, -0.6, 3.0, BOIS_DE_ROSE_PROFOND, 0.2)
        a.calque { g -> g.paint = radial(ce.x, ce.y, 700.0, 0.0 to c(ROSE_ANCIEN), 0.55 to c(ROSE_ANCIEN), 1.0 to c(BOIS_DE_ROSE)); g.fill(bas2) }
        a.ombreInterne(bas2, -1.4, 2.2, 3.0, BOIS_DE_ROSE_PROFOND, 0.24)
        lumiere(a, ce)
    }
    /** P3-A — P3 sans aucun arc : la lumière derrière le disque et les masses dont les bords suivent sa courbure. */
    private fun P3A(a: Atelier, ce: Cercle) { fondP3(a, ce); poserCercle(a, ce) }
    /** P3-B — P3 avec un seul anneau fin et complet, centré, sans arcs décalés. */
    private fun P3B(a: Atelier, ce: Cercle) = with(T) {
        fondP3(a, ce)
        a.calqueMasque(respiration) { g -> g.color = c(ROSE_ANCIEN_PROFOND, 0.72); g.stroke = trait(0.8); g.draw(disque(ce.x, ce.y, ce.r + 16)) }
        poserCercle(a, ce)
    }
    /** P6-B — les plans d'A1 ; trois courbes gravées seulement dans le croissant du premier plan, qui se resserrent avec lui ; rien dans le plan profond. */
    private fun P6B(a: Atelier, ce: Cercle) = with(T) {
        a.fond(POUDRE_CLAIR, POUDRE, 80.0, 0.0, 520.0, 624.0); halo(a, ce, 3.2, 0.45)
        val p = plans(ce); poserPlans(a, ce, p)
        fun r1(th: Double) = p.ra * (1 + 0.05 * sin(2 * th + 0.8) + 0.03 * sin(3 * th + 2.0 + 0.8))
        fun r2(th: Double) = p.r2 * (1 + 0.04 * sin(2 * th + 1.9) + 0.025 * sin(3 * th + 2.0 + 1.9))
        a.calque { g ->
            val bande = Area(p.premier); bande.subtract(Area(p.second)); g.clip(bande)
            for ((k, t) in listOf(0.28, 0.52, 0.76).withIndex()) {
                val c0 = Path2D.Double(); val n = 700
                for (m in 0..n) { val th = -1.3 + 4.1 * m / n
                    val x = (1 - t) * (ce.x + r1(th) * cos(th)) + t * (p.ox + r2(th) * cos(th)); val y = (1 - t) * (ce.y + r1(th) * sin(th)) + t * (p.oy + r2(th) * sin(th))
                    if (m == 0) c0.moveTo(x, y) else c0.lineTo(x, y) }
                g.color = c(ROSE_ANCIEN_PROFOND, 0.6 - 0.08 * k); g.stroke = trait(if (k == 1) 0.75 else 0.6); g.draw(c0)
            }
        }
        filetIvoire(a, p); poserCercle(a, ce)
    }
    val SELECTION by lazy { listOf(AFFINAGE[0],
        Proposition("P3A", "D1, sans arcs", "Médaillon solaire", ::P3A, "P3 sans aucun arc : il reste la lumière derrière le disque et les masses d'angle étagées, dont les bords suivent la courbure du disque. Aucun trait, aucun accent."),
        Proposition("P3B", "D1, un seul anneau", "Médaillon solaire", ::P3B, "P3 avec un seul anneau fin, complet et centré, à 3,6 mm du disque ; ni arcs décalés ni point framboise."),
        Proposition("P6B", "A1 + C1, revu", "Strates gravées", ::P6B, "Les plans d'A1 ; trois courbes fines gravées seulement dans le croissant du premier plan, qui se resserrent et s'écartent avec lui ; plus aucune courbe dans le plan profond.")) }

    val AFFINAGE = listOf(
        Proposition("P1", "A1 perfectionné", "Architecture organique", ::P1, "Les grandes découpes deviennent plus organiques ; le second plan, décentré vers le bas à droite, forme une bande en croissant (étroite à gauche, ample en bas à droite), jamais concentrique. Une nuance intermédiaire entre rose poudré soutenu et rose ancien ; un filet ivoire effilé là où les plans se resserrent."),
        Proposition("P2", "C1 perfectionné", "Courbes topographiques", ::P2, "Sept courbes au lieu de neuf, resserrées près du disque et de plus en plus espacées, libres et légères en s'éloignant ; épaisseurs et irrégularités propres à chaque courbe ; une lueur champagne rosé entre les deux premières, deux bandes à peine teintées plus loin."),
        Proposition("P3", "D1 perfectionné", "Médaillon solaire", ::P3, "Lumière douce derrière le disque (halo et liseré lumineux) ; anneau fin, deux arcs décalés, et deux grands arcs qui reprennent la courbure des masses d'angle ; masses plus présentes, étagées en bas à gauche, dont les bords sont des arcs concentriques au disque ; un point framboise."),
        Proposition("P4", "Hybridation A1 + D1", "Architecture solaire", ::P4, "Les plans découpés d'A1 ; la lumière et les anneaux de D1 sont gravés sur le plan avant et s'arrêtent net sur la découpe, comme intégrés à l'architecture ; filet ivoire ; un seul point framboise."),
        Proposition("P5", "Hybridation C1 + D1", "Rayonnement", ::P5, "Deux anneaux solaires nets tout près du disque, puis cinq courbes organiques de plus en plus libres et effacées ; lumière derrière le disque ; aucune masse, aucun accent : la plus épurée et la plus spirituelle."),
        Proposition("P6", "Hybridation A1 + C1", "Strates gravées", ::P6, "Les masses d'A1, dans lesquelles sont gravées des courbes de niveau fines, qui suivent leurs découpes : deux dans le premier plan, six dans le plan profond, deux dans la pièce d'angle ; le plan avant reste nu."),
    )

    fun rendre(p: Proposition, ce: Cercle): FairePartOutils.Toile {
        val a = Atelier(); p.dessin(a, ce); a.t.quantifier()
        FairePartRendu.poserColombe(a.t, 0, 0, true, 1.45, 0.09, "#DCCBC9", 3.0)
        return FairePartOutils.reduire(a.t, FairePartRendu.PX_APERCU, FairePartRendu.PX_APERCU)
    }
}

object FairePartCercleColombeProgramme {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = java.io.File(args.getOrNull(0) ?: "exports/faire-part-colombe/cercle-colombe")
        val codes = args.drop(1)
        println("Cercle et colombe : aperçus dans ${dossier.absolutePath}")
        for (p in FairePartCercleColombe.PROPOSITIONS) for (ce in FairePartCercleColombe.CERCLES) {
            val code = "${p.code}_${ce.code}"; if (codes.isNotEmpty() && code !in codes && p.code !in codes) continue
            val f = java.io.File(dossier, "${code}_apercu_141mm_300ppp.png")
            FairePartOutils.ecrirePng(FairePartCercleColombe.rendre(p, ce), f); println("  ${f.name}")
        }
        println("Terminé.")
    }
}

/** Affinage du 20 décembre : P1 à P6, chacune avec les deux cercles. Aperçus dans exports/faire-part-colombe/affinage/. */
object FairePartAffinageProgramme {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = java.io.File(args.getOrNull(0) ?: "exports/faire-part-colombe/affinage")
        val codes = args.drop(1)
        println("Affinage : aperçus dans ${dossier.absolutePath}")
        for (p in FairePartCercleColombe.AFFINAGE) for (ce in FairePartCercleColombe.CERCLES) {
            val code = "${p.code}_${ce.code}"; if (codes.isNotEmpty() && code !in codes && p.code !in codes) continue
            val f = java.io.File(dossier, "${code}_apercu_141mm_300ppp.png")
            FairePartOutils.ecrirePng(FairePartCercleColombe.rendre(p, ce), f); println("  ${f.name}")
        }
        println("Terminé.")
    }
}

/** Sélection du 20 décembre : P1, P3-A, P3-B et P6-B, chacune avec quatre disques (34, 44, 54 et 64 mm). */
object FairePartSelectionProgramme {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = java.io.File(args.getOrNull(0) ?: "exports/faire-part-colombe/selection")
        val codes = args.drop(1)
        println("Sélection : aperçus dans ${dossier.absolutePath}")
        for (p in FairePartCercleColombe.SELECTION) for (ce in FairePartCercleColombe.CERCLES_SELECTION) {
            val code = "${p.code}_${ce.code}"; if (codes.isNotEmpty() && code !in codes && p.code !in codes) continue
            val f = java.io.File(dossier, "${code}_apercu_141mm_300ppp.png")
            FairePartOutils.ecrirePng(FairePartCercleColombe.rendre(p, ce), f); println("  ${f.name}")
        }
        println("Terminé.")
    }
}

/**
 * Version mixte (20 décembre) : la grande hostie de H11-A1 avec les zones roses (découpes) calculées pour le disque
 * de F1-A, qui remontent plus haut. Pour P1 et pour A1. Aperçus dans exports/faire-part-colombe/mixte/.
 */
object FairePartMixteProgramme {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = java.io.File(args.getOrNull(0) ?: "exports/faire-part-colombe/mixte")
        val f1 = FairePartCercleColombe.CERCLES[0]; val h11 = FairePartCercleColombe.CERCLES[1]
        println("Versions mixtes : aperçus dans ${dossier.absolutePath}")
        val variantes = listOf<Pair<String, (Atelier, FairePartCercleColombe.Cercle) -> Unit>>(
            "P1" to { a, ce -> FairePartCercleColombe.P1g(a, ce, f1) },
            "A1" to { a, ce -> FairePartCercleColombe.A1g(a, ce, f1) },
            "A1_rayons" to { a, ce -> FairePartCercleColombe.A1g(a, ce, f1, rayons = true) })     // avec les rayons de D2
        val codes = args.drop(1)
        for ((code, dessin) in variantes) {
            if (codes.isNotEmpty() && code !in codes) continue
            val p = FairePartCercleColombe.Proposition(code, "", "", dessin, "")
            val f = java.io.File(dossier, (if (code == "A1_rayons") "A1_H11_zonesF1_rayons" else "${code}_H11_zonesF1") + "_apercu_141mm_300ppp.png")
            FairePartOutils.ecrirePng(FairePartCercleColombe.rendre(p, h11), f); println("  ${f.name}")
        }
        println("Terminé.")
    }
}
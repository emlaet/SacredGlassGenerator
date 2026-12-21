/*
 * FairePartFondsEditoriaux.kt — « Exploration artistique des fonds, étape 2 » (18 décembre 2026).
 *
 * Pistes « colombe seule » : la colombe B2 et son rameau, sans ogive ni médaillon, à la place et à la taille des
 * propositions de la veille (échelle 0,64, remontée de 30 u). Lecture graphique uniquement : aucun effet de verre,
 * aucun plomb, aucun grain. Huit directions : D, E, H, B (reprises) et I, J, K, L (nouvelles).
 *
 * Moteur : les fonds sont dessinés en vectoriel (Java2D) sur une toile de travail de 2496 px (4 px par u, 624 u =
 * 141 mm), calque par calque, puis la colombe est posée et l'ensemble réduit à 1665 px (Lanczos). Calques en mode
 * normal ou en mode produit (superposition translucide, comme un papier calque teinté). Les ombres, quand il y en a
 * (direction K seulement), sont des flous très légers d'une forme, teintés bois de rose.
 *
 * Lancement : flèche verte à côté de `object FairePartFondsEditoriauxProgramme` (en bas). Aperçus 141 mm, sans fond
 * perdu, dans exports/faire-part-colombe/fonds-editoriaux/. Arguments facultatifs : dossier, puis codes (ex. D K).
 */

import FairePartOutils.Toile
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.LinearGradientPaint
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.AffineTransform
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Point2D
import java.awt.image.BufferedImage
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object FairePartFondsEditoriaux {

    const val K = 4.0                                   // px par u sur la toile de travail
    val N = (624 * K).toInt()                           // 2496 px
    const val DY_COLOMBE = -30.0                        // u, comme pour les propositions « colombe seule »

    // ------------------------------------------------------------------ couleurs (famille du faire-part)
    object Teintes {
        const val IVOIRE = "#FBF3EA"            // ivoire chaud
        /** Les trois tons « champagne » dépendent de la variante choisie (voir `Variante`). */
        val CHAMPAGNE_CLAIR get() = variante.clair
        val CHAMPAGNE_MOYEN get() = variante.moyen
        val CHAMPAGNE get() = variante.fonce
        const val POUDRE_CLAIR = "#F8E5E1"
        const val POUDRE = "#F3D6D3"
        const val POUDRE_SOUTENU = "#EBC3C0"
        const val ROSE_ANCIEN = "#E2B1B0"
        const val ROSE_ANCIEN_PROFOND = "#D49C9F"
        const val BOIS_DE_ROSE = "#C48C90"
        const val BOIS_DE_ROSE_PROFOND = "#B27A80"
        const val FRAMBOISE = "#C2557D"
    }

    /**
     * Variantes de la teinte « champagne » (18 décembre) :
     *  ORIGINE        champagne chaude, proche du beige (première version) ;
     *  CHAMPAGNE_ROSE champagne rosée ;
     *  POUDRE_CLAIR   rose poudré clair à la place de la champagne.
     */
    enum class Variante(val suffixe: String, val nom: String, val clair: String, val moyen: String, val fonce: String) {
        ORIGINE("", "champagne d'origine", "#F6EADC", "#F2E0D2", "#EEDCC7"),
        CHAMPAGNE_ROSE("_CR", "champagne rosé", "#F8EBE5", "#F5E2DA", "#F0D8CE"),
        POUDRE_CLAIR("_PC", "rose poudré clair", "#FBEEEC", "#F8E5E3", "#F4DBD9"),
    }
    var variante = Variante.CHAMPAGNE_ROSE          // <-- swap ici
    /** Directions qui emploient la champagne (les autres ne changent pas d'une variante à l'autre). */
    val AVEC_CHAMPAGNE = setOf("D", "E", "H", "B", "J", "K")

    fun c(hex: String, a: Double = 1.0): Color {
        val v = FairePartOutils.rvb(hex); return Color(v[0], v[1], v[2], a.toFloat().coerceIn(0f, 1f))
    }
    fun degrade(x1: Double, y1: Double, x2: Double, y2: Double, vararg arrets: Pair<Double, String>, a: Double = 1.0) =
        LinearGradientPaint(Point2D.Double(x1, y1), Point2D.Double(x2, y2), arrets.map { it.first.toFloat() }.toFloatArray(),
            arrets.map { c(it.second, a) }.toTypedArray())

    // ------------------------------------------------------------------ formes
    /** Courbe fermée lisse (Catmull-Rom) passant par les points (x0, y0, x1, y1, …). */
    fun ferme(vararg v: Double, tension: Double = 1.0): Path2D.Double {
        val n = v.size / 2; val p = Path2D.Double(); p.moveTo(v[0], v[1])
        for (i in 0 until n) {
            val a = (i - 1 + n) % n; val b = i; val cc = (i + 1) % n; val d = (i + 2) % n
            p.curveTo(v[2 * b] + (v[2 * cc] - v[2 * a]) / 6 * tension, v[2 * b + 1] + (v[2 * cc + 1] - v[2 * a + 1]) / 6 * tension,
                v[2 * cc] - (v[2 * d] - v[2 * b]) / 6 * tension, v[2 * cc + 1] - (v[2 * d + 1] - v[2 * b + 1]) / 6 * tension, v[2 * cc], v[2 * cc + 1])
        }
        p.closePath(); return p
    }
    /** Courbe ouverte lisse passant par les points. */
    fun ouvert(vararg v: Double): Path2D.Double {
        val n = v.size / 2; val p = Path2D.Double(); p.moveTo(v[0], v[1])
        fun pt(i: Int) = i.coerceIn(0, n - 1)
        for (i in 0 until n - 1) {
            val a = pt(i - 1); val b = i; val cc = i + 1; val d = pt(i + 2)
            p.curveTo(v[2 * b] + (v[2 * cc] - v[2 * a]) / 6, v[2 * b + 1] + (v[2 * cc + 1] - v[2 * a + 1]) / 6,
                v[2 * cc] - (v[2 * d] - v[2 * b]) / 6, v[2 * cc + 1] - (v[2 * d + 1] - v[2 * b + 1]) / 6, v[2 * cc], v[2 * cc + 1])
        }
        return p
    }
    /** Échantillonne une courbe ouverte (Catmull-Rom) : liste de (x, y). */
    fun echantillons(v: DoubleArray, m: Int = 700): List<DoubleArray> {
        val n = v.size / 2
        fun pt(i: Int) = i.coerceIn(0, n - 1)
        val r = mutableListOf<DoubleArray>()
        for (k in 0..m) {
            val s = k.toDouble() / m * (n - 1); val i = min(s.toInt(), n - 2); val t = s - i
            val a = pt(i - 1); val b = i; val cc = i + 1; val d = pt(i + 2); val t2 = t * t; val t3 = t2 * t
            fun cr(j: Int) = 0.5 * (2 * v[2 * b + j] + (-v[2 * a + j] + v[2 * cc + j]) * t + (2 * v[2 * a + j] - 5 * v[2 * b + j] + 4 * v[2 * cc + j] - v[2 * d + j]) * t2 +
                    (-v[2 * a + j] + 3 * v[2 * b + j] - 3 * v[2 * cc + j] + v[2 * d + j]) * t3)
            r += doubleArrayOf(cr(0), cr(1))
        }
        return r
    }
    /** Ruban d'épaisseur variable le long d'une courbe ; profil(t) = épaisseur (u) pour t de 0 à 1 ; decalage(t) déplace le ruban sur la normale. */
    fun ruban(v: DoubleArray, profil: (Double) -> Double, decalage: (Double) -> Double = { 0.0 }): Path2D.Double {
        val e = echantillons(v); val m = e.size; val g = ArrayList<DoubleArray>(); val d = ArrayList<DoubleArray>()
        for (k in 0 until m) {
            val p0 = e[max(k - 1, 0)]; val p1 = e[min(k + 1, m - 1)]; val l = max(hypot(p1[0] - p0[0], p1[1] - p0[1]), 1e-9)
            val nx = -(p1[1] - p0[1]) / l; val ny = (p1[0] - p0[0]) / l; val t = k.toDouble() / (m - 1); val w = profil(t) / 2; val o = decalage(t)
            g += doubleArrayOf(e[k][0] + nx * (o + w), e[k][1] + ny * (o + w)); d += doubleArrayOf(e[k][0] + nx * (o - w), e[k][1] + ny * (o - w))
        }
        val p = Path2D.Double(); p.moveTo(g[0][0], g[0][1]); for (q in g.drop(1)) p.lineTo(q[0], q[1]); for (q in d.reversed()) p.lineTo(q[0], q[1]); p.closePath(); return p
    }
    fun cercle(x: Double, y: Double, r: Double) = Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r)
    fun pivote(s: Shape, angle: Double, x: Double, y: Double): Shape = AffineTransform.getRotateInstance(angle, x, y).createTransformedShape(s)
    fun trait(l: Double, vararg tirets: Double) = if (tirets.isEmpty()) BasicStroke(l.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    else BasicStroke(l.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, tirets.map { it.toFloat() }.toFloatArray(), 0f)
    private fun lisse(x: Double, a: Double, b: Double): Double { val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }

    // ------------------------------------------------------------------ atelier : toile flottante + calques
    enum class Mode { NORMAL, PRODUIT }

    class Atelier {
        val t = Toile(N, N)

        /** Fond : dégradé linéaire (en flottant, sans palier) entre deux teintes, de (x1, y1) à (x2, y2), en u. */
        fun fond(c1: String, c2: String, x1: Double, y1: Double, x2: Double, y2: Double) {
            val a = FairePartOutils.rvb(c1); val b = FairePartOutils.rvb(c2); val dx = x2 - x1; val dy = y2 - y1; val l2 = dx * dx + dy * dy
            IntStream.range(0, N).parallel().forEach { j ->
                for (i in 0 until N) {
                    val x = (i + 0.5) / K; val y = (j + 0.5) / K; val s = lisse(((x - x1) * dx + (y - y1) * dy) / l2, 0.0, 1.0).toFloat(); val o = 3 * (j * N + i)
                    for (k in 0..2) t.p[o + k] = a[k] + (b[k] - a[k]) * s
                }
            }
        }

        /** Dessine un calque en Java2D (coordonnées en u) puis le compose sur la toile. */
        fun calque(mode: Mode = Mode.NORMAL, opacite: Double = 1.0, dessin: (Graphics2D) -> Unit) {
            val im = BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB); val g = im.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY)
            g.scale(K, K); dessin(g); g.dispose()
            val px = (im.raster.dataBuffer as java.awt.image.DataBufferInt).data
            IntStream.range(0, N).parallel().forEach { j ->
                for (i in 0 until N) {
                    val v = px[j * N + i]; val a = ((v ushr 24) and 255) / 255f * opacite.toFloat(); if (a <= 0f) continue
                    val o = 3 * (j * N + i); val s = floatArrayOf(((v shr 16) and 255) / 255f, ((v shr 8) and 255) / 255f, (v and 255) / 255f)
                    for (k in 0..2) t.p[o + k] = when (mode) {
                        Mode.NORMAL -> t.p[o + k] * (1 - a) + s[k] * a
                        Mode.PRODUIT -> t.p[o + k] * (1 - a + s[k] * a)
                    }
                }
            }
        }

        /** Calque calculé point par point : f(x, y, rvba) en u, couleurs 0..1, alpha 0..1. */
        fun champ(mode: Mode = Mode.NORMAL, f: (Double, Double, FloatArray) -> Unit) {
            IntStream.range(0, N).parallel().forEach { j ->
                val s = FloatArray(4)
                for (i in 0 until N) {
                    s[3] = 0f; f((i + 0.5) / K, (j + 0.5) / K, s); val a = s[3]; if (a <= 0f) continue
                    val o = 3 * (j * N + i)
                    for (k in 0..2) t.p[o + k] = if (mode == Mode.NORMAL) t.p[o + k] * (1 - a) + s[k] * a else t.p[o + k] * (1 - a + s[k] * a)
                }
            }
        }

        /** Ombre très légère d'une forme : silhouette décalée de (dx, dy) u, adoucie (σ en u), teintée, en mode produit. */
        fun ombre(forme: Shape, dx: Double, dy: Double, sigma: Double, teinte: String, force: Double) {
            val im = BufferedImage(N, N, BufferedImage.TYPE_BYTE_GRAY); val g = im.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color.WHITE
            g.scale(K, K); g.translate(dx, dy); g.fill(forme); g.dispose()
            val b = (im.raster.dataBuffer as java.awt.image.DataBufferByte).data
            val m = FairePartOutils.flouGaussien(FloatArray(N * N) { (b[it].toInt() and 255) / 255f }, N, N, sigma * K)
            val tc = FairePartOutils.rvb(teinte)
            for (i in 0 until N * N) { val a = m[i] * force.toFloat(); if (a > 0.0005f) for (k in 0..2) t.p[3 * i + k] *= 1 - a * (1 - tc[k]) }
        }
    }

    // ================================================================== D — Biomorphisme sophistiqué
    private fun D(a: Atelier) = with(Teintes) {
        a.fond(POUDRE_CLAIR, POUDRE, 60.0, 40.0, 560.0, 620.0)
        // grande masse : berceau sous la colombe, venu du coin bas gauche, bord supérieur qui suit l'élan du vol
        val m1 = ferme(-60.0, 430.0, 40.0, 470.0, 150.0, 492.0, 262.0, 486.0, 360.0, 470.0, 450.0, 492.0, 515.0, 560.0, 548.0, 690.0, -60.0, 700.0)
        // masse moyenne : haut à droite, champagne, coupée par les bords
        val m2 = ferme(420.0, -50.0, 436.0, 40.0, 494.0, 104.0, 566.0, 142.0, 640.0, 150.0, 700.0, 128.0, 700.0, -50.0)
        // forme d'appoint, posée dans la grande masse : légère superposition
        val m3 = ferme(70.0, 560.0, 190.0, 520.0, 330.0, 530.0, 440.0, 572.0, 470.0, 640.0, 300.0, 700.0, 60.0, 700.0)
        // petit galet à droite, allongé dans l'axe du vol
        val m4 = pivote(ferme(540.0, 330.0, 580.0, 314.0, 622.0, 322.0, 640.0, 342.0, 606.0, 358.0, 560.0, 356.0), -0.55, 590.0, 336.0)
        a.calque { g ->
            g.paint = degrade(80.0, 470.0, 320.0, 690.0, 0.0 to ROSE_ANCIEN, 0.55 to ROSE_ANCIEN_PROFOND, 1.0 to BOIS_DE_ROSE); g.fill(m1)
            g.paint = degrade(450.0, 0.0, 650.0, 150.0, 0.0 to CHAMPAGNE_CLAIR, 1.0 to CHAMPAGNE); g.fill(m2)
            g.paint = degrade(560.0, 314.0, 630.0, 358.0, 0.0 to POUDRE_SOUTENU, 1.0 to ROSE_ANCIEN); g.fill(m4)
        }
        a.calque(Mode.PRODUIT, 0.3) { g -> g.paint = degrade(110.0, 530.0, 380.0, 660.0, 0.0 to ROSE_ANCIEN, 1.0 to BOIS_DE_ROSE); g.fill(m3) }
        a.calque { g ->
            // un fil qui double le bord de la grande masse, sur une partie seulement
            g.color = c(BOIS_DE_ROSE, 0.55); g.stroke = trait(0.7)
            g.draw(ouvert(236.0, 470.0, 300.0, 461.0, 360.0, 452.0, 420.0, 462.0, 470.0, 486.0))
            g.color = c(FRAMBOISE); g.fill(pivote(ferme(552.0, 420.0, 562.0, 414.0, 574.0, 418.0, 564.0, 425.0), -0.5, 563.0, 419.0))
        }
    }

    // ================================================================== E — Rubans fluides
    private fun E(a: Atelier) = with(Teintes) {
        a.fond(POUDRE_CLAIR, POUDRE, 300.0, 0.0, 300.0, 624.0)
        val r1 = doubleArrayOf(-40.0, 610.0, 80.0, 552.0, 220.0, 520.0, 360.0, 500.0, 468.0, 452.0, 556.0, 372.0, 664.0, 318.0)
        val r2 = doubleArrayOf(-30.0, 160.0, 70.0, 124.0, 180.0, 74.0, 300.0, 44.0, 420.0, 36.0, 530.0, 62.0, 664.0, 44.0)
        val r3 = doubleArrayOf(-30.0, 652.0, 110.0, 606.0, 290.0, 584.0, 450.0, 534.0, 580.0, 440.0, 664.0, 404.0)
        val p1 = { t: Double -> 3 + 42 * sin(PI * t.pow(0.62)).pow(1.4) }
        val p2 = { t: Double -> 1 + 17 * sin(PI * t.pow(1.35)).pow(1.6) }
        a.calque { g ->
            g.paint = degrade(0.0, 600.0, 640.0, 320.0, 0.0 to BOIS_DE_ROSE, 0.45 to ROSE_ANCIEN_PROFOND, 1.0 to POUDRE_SOUTENU); g.fill(ruban(r1, p1))
            g.paint = degrade(0.0, 150.0, 640.0, 40.0, 0.0 to CHAMPAGNE, 0.6 to POUDRE_SOUTENU, 1.0 to CHAMPAGNE); g.fill(ruban(r2, p2))
        }
        // reflet de pli : un fil ivoire qui suit le bord supérieur du ruban principal, là où il est le plus large
        a.calque(opacite = 0.8) { g -> g.paint = degrade(60.0, 560.0, 520.0, 440.0, 0.0 to IVOIRE, 1.0 to POUDRE_CLAIR)
            g.fill(ruban(r1, { t -> 0.9 * lisse(t, 0.05, 0.2) * (1 - lisse(t, 0.55, 0.8)) }, { t -> -(p1(t) / 2 - 2.2) })) }
        a.calque { g -> g.color = c(BOIS_DE_ROSE, 0.7); g.stroke = trait(0.75, 220.0, 7.0, 90.0, 6.0); g.draw(ouvert(*r3))
            g.color = c(FRAMBOISE); g.fill(cercle(598.0, 432.0, 3.6)) }
    }

    // ================================================================== H — Abstraction éditoriale
    private fun H(a: Atelier) = with(Teintes) {
        a.fond("#F6DEDA", POUDRE, 0.0, 0.0, 0.0, 624.0)
        val disque = cercle(472.0, 250.0, 222.0)
        val masse = ferme(-60.0, 452.0, 30.0, 470.0, 112.0, 520.0, 160.0, 586.0, 178.0, 690.0, -60.0, 700.0)
        a.calque { g ->
            g.paint = degrade(330.0, 90.0, 620.0, 420.0, 0.0 to CHAMPAGNE_CLAIR, 0.5 to CHAMPAGNE_MOYEN, 1.0 to CHAMPAGNE); g.fill(disque)
            g.paint = degrade(20.0, 470.0, 140.0, 660.0, 0.0 to ROSE_ANCIEN, 1.0 to BOIS_DE_ROSE); g.fill(masse)
        }
        a.calque { g ->
            g.color = c(BOIS_DE_ROSE, 0.75); g.stroke = trait(0.7)
            g.draw(java.awt.geom.Arc2D.Double(472.0 - 250, 250.0 - 250, 500.0, 500.0, -38.0, -80.0, java.awt.geom.Arc2D.OPEN))   // arc fin sous le disque
            g.stroke = trait(0.6); g.draw(java.awt.geom.Line2D.Double(388.0, 572.0, 528.0, 572.0))                             // filet éditorial
            g.color = c(FRAMBOISE); g.fill(cercle(536.0, 572.0, 5.2))
            g.color = c(BOIS_DE_ROSE, 0.75); for (k in 0..2) g.fill(cercle(388.0 + k * 9.0, 584.0, 0.9))                        // trois points de ponctuation
        }
    }

    // ================================================================== B — Voronoï fluide
    private fun B(a: Atelier) = with(Teintes) {
        a.fond(POUDRE_CLAIR, POUDRE, 100.0, 0.0, 520.0, 624.0)
        class S(val x: Double, val y: Double, val w: Double, val teinte: String?)    // teinte nulle : site fantôme (vide)
        val ss = listOf(
            S(452.0, 556.0, 34.0, ROSE_ANCIEN), S(560.0, 500.0, 16.0, POUDRE_SOUTENU), S(612.0, 604.0, 6.0, ROSE_ANCIEN_PROFOND), S(352.0, 628.0, 12.0, CHAMPAGNE),
            S(526.0, 624.0, 4.0, BOIS_DE_ROSE), S(616.0, 420.0, 2.0, CHAMPAGNE), S(392.0, 520.0, -8.0, POUDRE_SOUTENU),
            S(56.0, 52.0, 30.0, POUDRE_SOUTENU), S(156.0, 26.0, 4.0, CHAMPAGNE), S(22.0, 164.0, 6.0, ROSE_ANCIEN), S(112.0, 132.0, -6.0, CHAMPAGNE_CLAIR),
            S(300.0, 312.0, 120.0, null), S(210.0, 470.0, 10.0, null), S(300.0, 500.0, 0.0, null), S(470.0, 400.0, 10.0, null), S(500.0, 280.0, 20.0, null),
            S(612.0, 300.0, 0.0, null), S(240.0, 140.0, 20.0, null), S(380.0, 110.0, 20.0, null), S(540.0, 120.0, 20.0, null), S(140.0, 260.0, 0.0, null),
            S(40.0, 300.0, 0.0, null), S(70.0, 420.0, 0.0, null), S(200.0, 600.0, 0.0, null), S(640.0, 120.0, 0.0, null), S(260.0, 20.0, 0.0, null),
            S(90.0, 560.0, 0.0, null), S(300.0, 580.0, -10.0, null), S(470.0, 640.0, -30.0, null))
        val cols = ss.map { it.teinte?.let { h -> FairePartOutils.rvb(h) } }
        val lum = FairePartOutils.rvb(IVOIRE)
        a.champ { x, y, o ->
            var i1 = -1; var d1 = Double.MAX_VALUE; val d = DoubleArray(ss.size)
            for ((i, s) in ss.withIndex()) { d[i] = hypot(x - s.x, y - s.y) - s.w; if (d[i] < d1) { d1 = d[i]; i1 = i } }
            val cc = cols[i1] ?: return@champ
            var somme = 0.0; for (i in d.indices) if (i != i1) somme += exp(-(d[i] - d1) / 14.0)
            val front = -7.0 * kotlin.math.ln(somme); val e = front - 3.2                       // demi-joint de 3,2 u, angles très arrondis
            val cov = (e * K + 0.5).coerceIn(0.0, 1.0); if (cov <= 0) return@champ
            val s = ss[i1]; val ux = (300 - s.x); val uy = (305 - s.y); val nu = hypot(ux, uy)
            val vers = (((x - s.x) * ux + (y - s.y) * uy) / nu / 60.0).coerceIn(-1.0, 1.0)      // plus clair du côté de la colombe
            val coeur = 0.10 * lisse(e, 2.0, 40.0) * (0.5 + 0.5 * vers)
            for (k in 0..2) o[k] = (cc[k] + (lum[k] - cc[k]) * coeur).toFloat()
            o[3] = cov.toFloat()
        }
    }

    // ================================================================== I — Morphing organique (masses qui fusionnent)
    private fun I(a: Atelier) = with(Teintes) {
        a.fond(POUDRE_CLAIR, POUDRE, 80.0, 0.0, 560.0, 624.0)
        class Boule(val x: Double, val y: Double, val rx: Double, val ry: Double, val ang: Double, val s: Double)
        val bs = listOf(
            Boule(-20.0, 650.0, 190.0, 130.0, -0.3, 1.0), Boule(222.0, 612.0, 96.0, 52.0, -0.12, 0.85), Boule(318.0, 640.0, 60.0, 40.0, 0.0, 0.7),
            Boule(436.0, 612.0, 118.0, 58.0, -0.38, 0.95), Boule(600.0, 500.0, 70.0, 46.0, -0.9, 0.8), Boule(668.0, 392.0, 86.0, 128.0, 0.0, 1.0),
            Boule(660.0, 0.0, 170.0, 96.0, 0.35, 0.62), Boule(530.0, 62.0, 56.0, 30.0, 0.4, 0.6))
        val ca = FairePartOutils.rvb(POUDRE_SOUTENU); val cb = FairePartOutils.rvb(ROSE_ANCIEN); val cc = FairePartOutils.rvb(ROSE_ANCIEN_PROFOND)
        val lx = -0.6; val ly = -0.8                                                                // lumière venue d'en haut à gauche
        a.champ { x, y, o ->
            var f = 0.0; var gx = 0.0; var gy = 0.0
            for (b in bs) {
                val dx = x - b.x; val dy = y - b.y; val c0 = cos(b.ang); val s0 = sin(b.ang)
                val u = (dx * c0 + dy * s0) / b.rx; val v = (-dx * s0 + dy * c0) / b.ry; val e = b.s * exp(-(u * u + v * v))
                if (e < 1e-6) continue
                f += e; val du = -2 * u * e / b.rx; val dv = -2 * v * e / b.ry; gx += du * c0 - dv * s0; gy += du * s0 + dv * c0
            }
            val gn = max(hypot(gx, gy), 1e-9); val dist = (f - 0.42) / gn                              // distance approchée au bord
            val cov = (dist * K + 0.5).coerceIn(0.0, 1.0); if (cov <= 0) return@champ
            val prof = lisse(f, 0.42, 1.25)                                                             // volume : bord champagne, cœur bois de rose
            val t1 = min(prof * 1.6, 1.0); val t2 = max(prof * 1.6 - 1, 0.0) / 0.6
            val modele = 0.035 * (-(gx * lx + gy * ly) / gn) * (1 - lisse(f, 0.42, 1.3) * 0.5)          // modelé mat, très doux
            for (k in 0..2) {
                val base = ca[k] + (cb[k] - ca[k]) * t1 + (cc[k] - cb[k]) * t2.coerceIn(0.0, 1.0)
                o[k] = (base * (1 + modele)).toFloat().coerceIn(0f, 1f)
            }
            o[3] = cov.toFloat()
        }
        a.calque { g -> g.color = c(FRAMBOISE); g.fill(cercle(486.0, 116.0, 4.0)) }
    }

    // ================================================================== J — Couches translucides
    private fun J(a: Atelier) = with(Teintes) {
        a.fond("#F9E9E4", POUDRE, 0.0, 0.0, 200.0, 624.0)
        val s1 = ferme(-60.0, 230.0, 46.0, 284.0, 104.0, 400.0, 96.0, 540.0, 190.0, 700.0, -60.0, 700.0)
        val s2 = ferme(40.0, 700.0, 150.0, 604.0, 320.0, 552.0, 500.0, 540.0, 640.0, 462.0, 700.0, 470.0, 700.0, 700.0)
        val s3 = ferme(360.0, -60.0, 414.0, 54.0, 528.0, 136.0, 690.0, 172.0, 700.0, -60.0)
        val s4 = ferme(512.0, 256.0, 600.0, 214.0, 700.0, 236.0, 700.0, 430.0, 604.0, 404.0, 546.0, 330.0)
        val s5 = ferme(-60.0, -60.0, 170.0, -60.0, 136.0, 36.0, 40.0, 96.0, -60.0, 120.0)
        a.calque(Mode.PRODUIT, 0.55) { g -> g.color = c(POUDRE_SOUTENU); g.fill(s1) }
        a.calque(Mode.PRODUIT, 0.5) { g -> g.paint = degrade(100.0, 560.0, 640.0, 640.0, 0.0 to ROSE_ANCIEN, 1.0 to POUDRE_SOUTENU); g.fill(s2) }
        a.calque(Mode.PRODUIT, 0.6) { g -> g.color = c(CHAMPAGNE); g.fill(s3) }
        a.calque(Mode.PRODUIT, 0.45) { g -> g.color = c(ROSE_ANCIEN); g.fill(s4) }
        a.calque(Mode.PRODUIT, 0.45) { g -> g.color = c(CHAMPAGNE); g.fill(s5) }
        a.calque { g ->
            g.color = c(BOIS_DE_ROSE, 0.6); g.stroke = trait(0.65); g.draw(s2)                         // contour visible
            g.color = c(BOIS_DE_ROSE, 0.28); g.stroke = trait(0.55, 30.0, 6.0); g.draw(s4)              // contour suggéré
            g.color = c(IVOIRE, 0.9); g.stroke = trait(0.8); g.draw(s3)                                 // tranche claire du papier
        }
    }

    // ================================================================== K — Découpe sculpturale (plans de papier superposés)
    private fun K(a: Atelier) = with(Teintes) {
        val fondProfond = ferme(-60.0, -60.0, 700.0, -60.0, 700.0, 700.0, -60.0, 700.0)
        // du plus lointain au plus proche ; chaque plan couvre le haut de la carte et s'arrête sur une coupe courbe
        val p1 = Area(ferme(-60.0, -60.0, 700.0, -60.0, 700.0, 300.0, 620.0, 360.0, 560.0, 470.0, 470.0, 580.0, 330.0, 628.0, 160.0, 640.0, -60.0, 620.0))
        val p2 = Area(ferme(-60.0, -60.0, 700.0, -60.0, 700.0, 380.0, 600.0, 430.0, 480.0, 500.0, 330.0, 560.0, 170.0, 584.0, 40.0, 560.0, -60.0, 600.0))
        val p3 = Area(ferme(-60.0, -60.0, 700.0, -60.0, 700.0, 440.0, 610.0, 468.0, 500.0, 470.0, 410.0, 482.0, 310.0, 512.0, 180.0, 520.0, 60.0, 494.0, -60.0, 470.0))
        p3.subtract(Area(pivote(ferme(498.0, 40.0, 560.0, 18.0, 626.0, 40.0, 650.0, 100.0, 610.0, 150.0, 540.0, 138.0, 502.0, 96.0), 0.12, 570.0, 84.0)))   // fenêtre découpée
        a.calque { g -> g.paint = degrade(0.0, 560.0, 0.0, 660.0, 0.0 to ROSE_ANCIEN_PROFOND, 1.0 to BOIS_DE_ROSE); g.fill(fondProfond) }
        a.ombre(p1, 0.6, 1.6, 2.4, BOIS_DE_ROSE_PROFOND, 0.16)
        a.calque { g -> g.paint = degrade(0.0, 500.0, 600.0, 600.0, 0.0 to ROSE_ANCIEN, 1.0 to POUDRE_SOUTENU); g.fill(p1) }
        a.ombre(p2, 0.6, 1.6, 2.4, BOIS_DE_ROSE_PROFOND, 0.15)
        a.calque { g -> g.paint = degrade(0.0, 420.0, 640.0, 520.0, 0.0 to CHAMPAGNE, 1.0 to POUDRE_SOUTENU); g.fill(p2) }
        // liseré framboise glissé sous la coupe du premier plan, sur une partie seulement
        a.calque { g -> g.color = c(FRAMBOISE)
            g.fill(ruban(doubleArrayOf(250.0, 521.0, 310.0, 512.0, 360.0, 497.0, 410.0, 482.0, 460.0, 474.0), { t -> 5.4 * sin(PI * t).pow(0.8) }, { 0.0 })) }
        a.ombre(p3, 0.6, 1.8, 2.6, BOIS_DE_ROSE_PROFOND, 0.15)
        a.calque { g -> g.paint = degrade(80.0, 0.0, 560.0, 520.0, 0.0 to "#F8E6E2", 1.0 to POUDRE); g.fill(p3) }
    }

    // ================================================================== L — Lignes libres
    private fun L(a: Atelier) = with(Teintes) {
        a.fond("#F8E5E1", "#F2D3D0", 40.0, 0.0, 580.0, 624.0)
        a.calque { g ->
            g.color = c(BOIS_DE_ROSE, 0.9); g.stroke = trait(1.1)
            g.draw(ouvert(-20.0, 566.0, 110.0, 528.0, 250.0, 498.0, 390.0, 482.0, 508.0, 442.0, 594.0, 368.0, 650.0, 326.0))
            g.color = c(BOIS_DE_ROSE, 0.75); g.stroke = trait(0.75, 160.0, 8.0, 46.0, 8.0, 230.0, 10.0)
            g.draw(ouvert(-20.0, 596.0, 130.0, 560.0, 296.0, 540.0, 430.0, 546.0, 552.0, 580.0, 650.0, 634.0))
            g.color = c(IVOIRE, 0.95); g.stroke = trait(1.5)
            g.draw(ouvert(140.0, 650.0, 230.0, 600.0, 360.0, 566.0, 470.0, 548.0, 560.0, 520.0))
            g.color = c(BOIS_DE_ROSE, 0.7); g.stroke = trait(0.7, 90.0, 7.0)
            g.draw(ouvert(438.0, -20.0, 506.0, 52.0, 580.0, 96.0, 650.0, 116.0))
            g.color = c(BOIS_DE_ROSE, 0.8); g.stroke = trait(0.75)
            g.draw(ouvert(70.0, -20.0, 64.0, 46.0, 34.0, 98.0, -20.0, 132.0))
            for (k in 0..2) { val x = 300.0 + 10 * k; g.draw(java.awt.geom.Line2D.Double(x, 556.0 + 0.1 * k, x - 2.0, 566.0)) }   // trois incises
            g.color = c(FRAMBOISE); g.fill(cercle(508.0, 442.0, 4.0))
            g.color = c(BOIS_DE_ROSE, 0.7); g.fill(cercle(560.0, 520.0, 1.6))
        }
    }

    data class Direction(val code: String, val titre: String, val dessin: (Atelier) -> Unit, val principe: String, val couleurs: String)
    val DIRECTIONS = listOf(
        Direction("D", "Biomorphisme sophistiqué", ::D, "Une grande masse en berceau sous la colombe, dont le bord suit l'élan du vol ; une masse champagne en haut à droite ; un galet dans l'axe du vol ; une forme translucide qui creuse doucement la masse ; un fil partiel et une graine framboise.",
            "rose poudré clair et poudré (fond), rose ancien → bois de rose, champagne, poudré soutenu, framboise (graine)"),
        Direction("E", "Rubans fluides", ::E, "Un ruban principal qui s'épaissit en bas à gauche et s'effile vers la droite, sous la colombe ; un ruban champagne très fin en haut ; un reflet ivoire de pli ; un fil interrompu ; un point framboise.",
            "poudré (fond), bois de rose → rose ancien → poudré soutenu, champagne, ivoire chaud, framboise (point)"),
        Direction("H", "Abstraction éditoriale", ::H, "Un grand disque champagne décentré, coupé par les bords, derrière la tête et le rameau ; une masse rose ancien dans l'angle ; un arc fin, un filet, un point framboise et trois points.",
            "poudré (fond), champagne clair → champagne (disque), rose ancien → bois de rose (masse), framboise (point)"),
        Direction("B", "Voronoï fluide", ::B, "Deux grappes de cellules aux angles très arrondis, de tailles très inégales, en bas à droite et en haut à gauche ; joints clairs ; chaque cellule s'éclaire du côté de la colombe.",
            "poudré (fond), poudré soutenu, rose ancien, rose ancien profond, champagne, bois de rose (une cellule)"),
        Direction("I", "Morphing organique", ::I, "Des masses mates qui fusionnent en une chaîne sculpturale sous la colombe, et une autre en haut à droite ; bord poudré soutenu, cœur rose ancien profond, modelé mat très doux venu d'en haut à gauche.",
            "poudré (fond), poudré soutenu → rose ancien → rose ancien profond, framboise (point)"),
        Direction("J", "Couches translucides", ::J, "Cinq feuilles souples venues des bords, superposées en transparence comme du papier calque teinté ; un contour visible, un contour suggéré, une tranche ivoire.",
            "poudré (fond), poudré soutenu, rose ancien, champagne, ivoire chaud (tranche), bois de rose (contours)"),
        Direction("K", "Découpe sculpturale", ::K, "Trois plans de papier découpés en courbes qui montent vers la droite avec le vol, une fenêtre découpée en haut à droite, des ombres de papier à peine perceptibles et un liseré framboise glissé sous une coupe.",
            "poudré clair (plan avant), champagne → poudré soutenu, rose ancien, rose ancien profond → bois de rose (fond), framboise (liseré)"),
        Direction("L", "Lignes libres", ::L, "Quelques lignes seulement : une longue courbe qui porte la colombe, une seconde interrompue qui s'en écarte, un trait ivoire, deux lignes d'angle, trois incises et un point framboise.",
            "poudré (fond), bois de rose (lignes), ivoire chaud (trait), framboise (point)"),
    )

    fun rendre(d: Direction): Toile {
        val a = Atelier(); d.dessin(a); a.t.quantifier()
        FairePartRendu.poserColombe(a.t, 0, (DY_COLOMBE * K).roundToInt(), true, 1.45, 0.09, "#DCCBC9", 3.0)
        return FairePartOutils.reduire(a.t, FairePartRendu.PX_APERCU, FairePartRendu.PX_APERCU)
    }
}

object FairePartFondsEditoriauxProgramme {
    /**
     * Par défaut : les huit directions dans la variante choisie (`variante`, « swap ici »).
     * Argument « variantes » : toutes les directions dans la teinte d'origine, et celles qui emploient la champagne
     * dans les deux autres variantes (suffixes _CR et _PC).
     * Autres arguments : dossier de sortie, puis codes (ex. D K).
     */
    @JvmStatic
    fun main(args: Array<String>) {
        val toutes = "variantes" in args; val reste = args.filter { it != "variantes" }
        val dossier = java.io.File(reste.getOrNull(0) ?: "exports/faire-part-colombe/fonds-editoriaux")
        val codes = reste.drop(1)
        println("Fonds éditoriaux : aperçus dans ${dossier.absolutePath}")
        val choisie = FairePartFondsEditoriaux.variante
        val variantes = if (toutes) FairePartFondsEditoriaux.Variante.values().toList() else listOf(choisie)
        for (d in FairePartFondsEditoriaux.DIRECTIONS.filter { codes.isEmpty() || it.code in codes }) for (v in variantes) {
            if (toutes && v != FairePartFondsEditoriaux.Variante.ORIGINE && d.code !in FairePartFondsEditoriaux.AVEC_CHAMPAGNE) continue
            FairePartFondsEditoriaux.variante = v
            val f = java.io.File(dossier, "${d.code}${if (d.code in FairePartFondsEditoriaux.AVEC_CHAMPAGNE) v.suffixe else ""}_apercu_141mm_300ppp.png")
            FairePartOutils.ecrirePng(FairePartFondsEditoriaux.rendre(d), f); println("  ${f.name}")
        }
        FairePartFondsEditoriaux.variante = choisie
        println("Terminé.")
    }
}
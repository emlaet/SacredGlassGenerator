/*
 * MugCommun.kt — socle commun des décors de mug « colombe » (14 pistes, brief du 21 décembre 2026).
 *
 * Portage en Kotlin de esquisses_reference.py (source de vérité), rendu sur le processeur avec Java2D, comme le
 * faire-part : pas de fenêtre OpenRNDR. Une piste = un fichier MugPisteXX….kt ; ce fichier réunit ce qu'elles
 * partagent :
 *   - le repère : image de 2700 × 1050 px, F = (2116, 525) face principale, B = (586, 525) dos ;
 *   - ToileMug : le fond calculé pixel par pixel, à la résolution de rendu (S = 2, soit 5400 × 2100) ;
 *   - DessinMug : les formes posées sur le fond (équivalent de la classe K du Python, avec cairo → Java2D) ;
 *   - ColombePistes : la colombe vectorielle du faire-part (FairePartDonnees.colombe()), sans rameau ;
 *   - l'export (PNG sRGB 8 bits, 300 ppp) et la comparaison avec les images de référence.
 *
 * Comme l'esquisse, chaque piste est calculée en 5400 × 2100, puis réduite par moyenne de 2 × 2 pixels
 * (cv2.INTER_AREA) pour donner le fichier de 2700 × 1050. La version 5400 × 2100 est l'image de rendu elle-même :
 * même géométrie.
 *
 * Couleurs : sRGB partout ; les mélanges interpolent les composantes sRGB (mix, rampe). Hasard : PyRandom
 * (OutilsReference.kt), identique à random.Random de Python. Bruits : data/bruits.txt (NoiseField).
 *
 * Lancement : flèche verte à côté de `object MugPistesProgramme` (en bas de ce fichier). Sorties dans
 * exports/mug-pistes/ ; images de référence lues dans references/ (facultatif, pour la comparaison).
 */

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import java.util.stream.IntStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ================================================================== repère et couleurs

object RepereMug {
    const val W = 2700
    const val H = 1050
    /** Facteur de rendu de l'esquisse : tout est calculé en 5400 × 2100. */
    const val S = 2
    const val WS = W * S
    const val HS = H * S
    val F = doubleArrayOf(2116.0, 525.0)
    val B = doubleArrayOf(586.0, 525.0)
    const val IV = "#F7EFDD"
    const val IV2 = "#E9DDBF"
    const val OC = "#D9A441"
    const val OC2 = "#EDC675"

    /** Vrai si le point est hors des deux cercles réservés (far du Python). */
    fun far(x: Double, y: Double, a: Double = 372.0, b: Double = 372.0) =
        hypot(x - F[0], y - F[1]) > a && hypot(x - B[0], y - B[1]) > b
}

/** Couleur sRGB, composantes 0..1 (hx du Python). */
class Rgb(val r: Double, val g: Double, val b: Double) {
    operator fun times(k: Double) = Rgb(r * k, g * k, b * k)
    fun awt(): Color = Color(q(r), q(g), q(b))
    private fun q(v: Double) = (v.coerceIn(0.0, 1.0) * 255).roundToInt()

    companion object {
        fun hex(h: String): Rgb {
            val v = h.removePrefix("#").toInt(16)
            return Rgb(((v shr 16) and 255) / 255.0, ((v shr 8) and 255) / 255.0, (v and 255) / 255.0)
        }
        /** mix(a, b, t) : interpolation linéaire des composantes sRGB. */
        fun mix(a: Rgb, b: Rgb, t: Double) = Rgb(a.r * (1 - t) + b.r * t, a.g * (1 - t) + b.g * t, a.b * (1 - t) + b.b * t)
        fun mix(a: String, b: String, t: Double) = mix(hex(a), hex(b), t)
    }
}

/** ramp du Python : interpolation linéaire des composantes sRGB entre des arrêts (np.interp), bornée aux bouts. */
class RampeMug(arrets: List<Pair<Double, String>>) {
    private val p = arrets.map { it.first }.toDoubleArray()
    private val c = arrets.map { Rgb.hex(it.second) }
    fun at(t: Double): Rgb {
        if (t <= p[0]) return c[0]
        if (t >= p[p.size - 1]) return c[c.size - 1]
        var i = 0; while (t > p[i + 1]) i++
        return Rgb.mix(c[i], c[i + 1], (t - p[i]) / (p[i + 1] - p[i]))
    }
}

/** pol du Python : point à la distance r et à l'angle a de o (0 vers la droite, sens horaire à l'écran). */
fun pol(o: DoubleArray, r: Double, a: Double) = doubleArrayOf(o[0] + r * cos(a), o[1] + r * sin(a))

// ================================================================== bruits

object BruitsMug {
    /** Fichier lu au premier usage. Peut être changé avant (chemin relatif à la racine du projet). */
    var fichier = File("data/bruits.txt")
    val champs: Map<String, NoiseField> by lazy {
        if (!fichier.exists()) error("Fichier des bruits introuvable : ${fichier.absolutePath}\n" +
                "Copie bruits.txt dans le dossier « data » à la racine du projet (au même niveau que « src »).")
        NoiseField.load(fichier)
    }
    fun champ(cle: String): NoiseField = champs[cle] ?: error("bruit « $cle » absent de ${fichier.path}")
}

// ================================================================== fond calculé pixel par pixel

/**
 * Image de rendu en 5400 × 2100, composantes sRGB 0..1 en simple précision (comme le float32 du Python).
 * Le pixel (i, j) correspond au point du repère (i / S, j / S), comme np.mgrid[...] / S.
 */
class ToileMug {
    val n = RepereMug.WS * RepereMug.HS
    val r = FloatArray(n); val g = FloatArray(n); val b = FloatArray(n)

    fun set(k: Int, c: Rgb) { r[k] = c.r.toFloat(); g[k] = c.g.toFloat(); b[k] = c.b.toFloat() }

    companion object {
        /** Boucle sur les lignes de l'image de rendu, sur plusieurs fils. */
        fun parLignes(action: (j: Int) -> Unit) = IntStream.range(0, RepereMug.HS).parallel().forEach { action(it) }

        /** np.gradient d'un champ 2D (différences centrées, premier ordre aux bords), divisé par le pas h. */
        fun gradient(v: FloatArray, h: Float = 1f): Pair<FloatArray, FloatArray> {
            val w = RepereMug.WS; val hh = RepereMug.HS
            val gy = FloatArray(v.size); val gx = FloatArray(v.size)
            parLignes { j ->
                for (i in 0 until w) {
                    val k = j * w + i
                    gx[k] = when (i) { 0 -> (v[k + 1] - v[k]) / h; w - 1 -> (v[k] - v[k - 1]) / h; else -> (v[k + 1] - v[k - 1]) / (2f * h) }
                    gy[k] = when (j) { 0 -> (v[k + w] - v[k]) / h; hh - 1 -> (v[k] - v[k - w]) / h; else -> (v[k + w] - v[k - w]) / (2f * h) }
                }
            }
            return gy to gx
        }

        /** cv2.GaussianBlur(…, (0, 0), sigma) sur un plan float32, bord BORDER_REFLECT_101. */
        fun flouGaussien(p: FloatArray, sigma: Double): FloatArray {
            val ks = ((sigma * 4 * 2 + 1).roundToInt()) or 1
            val c = ks / 2
            val k = DoubleArray(ks) { exp(-((it - c) * (it - c)) / (2 * sigma * sigma)) }
            val s = k.sum(); for (i in k.indices) k[i] /= s
            val w = RepereMug.WS; val h = RepereMug.HS
            fun refl(i: Int, n: Int): Int { var x = i; while (x < 0 || x >= n) x = if (x < 0) -x else 2 * n - 2 - x; return x }
            val tmp = FloatArray(p.size); val out = FloatArray(p.size)
            parLignes { j -> for (i in 0 until w) { var a = 0.0; for (t in 0 until ks) a += k[t] * p[j * w + refl(i + t - c, w)]; tmp[j * w + i] = a.toFloat() } }
            parLignes { j -> for (i in 0 until w) { var a = 0.0; for (t in 0 until ks) a += k[t] * tmp[refl(j + t - c, h) * w + i]; out[j * w + i] = a.toFloat() } }
            return out
        }
    }

    /** Image 8 bits : np.clip(im, 0, 1) * 255 puis troncature (astype(np.uint8)), comme la classe K. */
    fun image(): BufferedImage {
        val img = BufferedImage(RepereMug.WS, RepereMug.HS, BufferedImage.TYPE_INT_RGB)
        val px = (img.raster.dataBuffer as java.awt.image.DataBufferInt).data
        fun q(v: Float) = (v.coerceIn(0f, 1f) * 255f).toInt()
        parLignes { j -> for (i in 0 until RepereMug.WS) { val k = j * RepereMug.WS + i; px[k] = (q(r[k]) shl 16) or (q(g[k]) shl 8) or q(b[k]) } }
        return img
    }

    fun remplir(c: Rgb) { for (k in 0 until n) set(k, c) }
}

/**
 * Coloration par bandes (lines1d du Python) : suite de bandes de largeurs tirées au hasard, puis couleur moyenne
 * des bandes couvertes par la variation locale de v (table cumulée) — sans cela les filets deviennent pointillés.
 */
object BandesMug {
    class Couleur(val hex: String, val type: Int)

    fun colorer(v: FloatArray, graine: Long, n: Float, largeurs: Map<Int, Pair<Double, Double>>, couleurs: List<Couleur>,
                toile: ToileMug) {
        val rnd = PyRandom(graine)
        val e = mutableListOf(0.0); val c = mutableListOf<Rgb>()
        var dernier: Couleur? = null
        while (e.last() < n) {
            // les doublons de la liste sont voulus ; « x != last » écarte toutes les entrées égales à la dernière
            val choix = rnd.choice(couleurs.filter { dernier == null || it.hex != dernier!!.hex || it.type != dernier!!.type })
            dernier = choix
            val (a, b) = largeurs.getValue(choix.type)
            e.add(e.last() + rnd.uniform(a, b)); c.add(Rgb.hex(choix.hex))
        }
        val q = 0.05; val m = (e.last() / q).toInt() + 2
        // ix = clip(searchsorted(e, arange(m) * q) - 1, 0, len(c) - 1)
        val lr = DoubleArray(m + 1); val lg = DoubleArray(m + 1); val lb = DoubleArray(m + 1)
        var p = 0
        for (k in 0 until m) {
            val t = k * q
            while (p < e.size && e[p] < t) p++          // searchsorted, côté gauche
            val ix = (p - 1).coerceIn(0, c.size - 1)
            lr[k + 1] = lr[k] + c[ix].r; lg[k + 1] = lg[k] + c[ix].g; lb[k + 1] = lb[k] + c[ix].b
        }
        val (gy, gx) = ToileMug.gradient(v)
        val qf = 0.05f; val mf = m.toFloat()
        ToileMug.parLignes { j ->
            for (i in 0 until RepereMug.WS) {
                val k = j * RepereMug.WS + i
                val gr = (hypot(gy[k].toDouble(), gx[k].toDouble()).toFloat() * 1.5f).coerceIn(0.1f, 120f)
                val a = ((v[k] - gr / 2f) / qf).coerceIn(0f, mf - 1f).toInt()
                var b = ((v[k] + gr / 2f) / qf).coerceIn(1f, mf).toInt()
                b = max(b, a + 1)
                val d = (b - a).toDouble()
                toile.r[k] = ((lr[b] - lr[a]) / d).toFloat(); toile.g[k] = ((lg[b] - lg[a]) / d).toFloat(); toile.b[k] = ((lb[b] - lb[a]) / d).toFloat()
            }
        }
    }
}

// ================================================================== formes (classe K du Python)

/**
 * Dessin des formes sur l'image de rendu, en coordonnées du repère (Graphics2D mis à l'échelle S).
 * Extrémités et jonctions arrondies. lineScale multiplie l'épaisseur des traits de moins de 3 px.
 */
class DessinMug(val img: BufferedImage, val lead: String, val lineScale: Double = 1.0) {
    val g: Graphics2D = img.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        transform = AffineTransform.getScaleInstance(RepereMug.S.toDouble(), RepereMug.S.toDouble())
    }
    var chemin = Path2D.Double()

    fun largeur(lw: Double) = if (lw < 3.0) lw * lineScale else lw
    private fun trait(lw: Double) = BasicStroke(largeur(lw).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    private fun couleur(c: Any) { g.color = when (c) { is String -> Rgb.hex(c).awt(); is Rgb -> c.awt(); else -> error("couleur") } }

    // --- chemin (contexte cairo)
    fun newPath() { chemin = Path2D.Double() }
    fun moveTo(x: Double, y: Double) = chemin.moveTo(x, y)
    fun lineTo(x: Double, y: Double) { if (chemin.currentPoint == null) chemin.moveTo(x, y) else chemin.lineTo(x, y) }
    fun curveTo(x1: Double, y1: Double, x2: Double, y2: Double, x3: Double, y3: Double) = chemin.curveTo(x1, y1, x2, y2, x3, y3)
    fun closePath() = chemin.closePath()
    fun moveTo(p: DoubleArray) = moveTo(p[0], p[1])
    fun lineTo(p: DoubleArray) = lineTo(p[0], p[1])
    fun curveTo(a: DoubleArray, b: DoubleArray, c: DoubleArray) = curveTo(a[0], a[1], b[0], b[1], c[0], c[1])

    /** fs : remplir puis tracer le contour (couleur lc, ou le plomb de la piste). */
    fun fs(c: Any, lw: Double, lc: Any? = null) {
        couleur(c); g.fill(chemin)
        if (lw > 0) { couleur(lc ?: lead); g.stroke = trait(lw); g.draw(chemin) }
        newPath()
    }
    /** st : tracer seulement. */
    fun st(c: Any, lw: Double) { couleur(c); g.stroke = trait(lw); g.draw(chemin); newPath() }

    fun disc(o: DoubleArray, r: Double, c: Any, lw: Double = 0.0, lc: Any? = null) {
        newPath(); chemin.append(Ellipse2D.Double(o[0] - r, o[1] - r, 2 * r, 2 * r), false); fs(c, lw, lc)
    }
    fun ring(o: DoubleArray, r: Double, c: Any, lw: Double) {
        newPath(); chemin.append(Ellipse2D.Double(o[0] - r, o[1] - r, 2 * r, 2 * r), false); st(c, lw)
    }

    /** spark du Python : étoile à branches effilées (n = 4 : deux branches longues, deux à 62 %). */
    fun spark(o: DoubleArray, r: Double, c: Any, a: Double = 0.0, w: Double = 0.11, n: Int = 4) {
        newPath()
        for (i in 0 until 2 * n) {
            val f = (if (i % 2 == 0) 1.0 else w) * (if (i % 4 == 0 || n != 4) 1.0 else (if (i % 2 == 0) 0.62 else 1.0))
            lineTo(pol(o, r * f, a + PI * i / n))
        }
        closePath(); fs(c, 0.0)
    }

    /** La colombe, puis fin du dessin. */
    fun colombe(line: Double, corps: String = RepereMug.IV) { ColombePistes.dessiner(g, lead, line, corps); g.dispose() }
}

// ================================================================== colombe vectorielle

/**
 * Colombe du faire-part (pièces vectorielles), sans rameau. Le centre de son cercle englobant est posé sur F, avec
 * un rayon de 201 px. Corps IV ; lignes intérieures (3,5 px) et œil dans la couleur de contour de la piste.
 * Contour extérieur : comme dans l'esquisse (dilatation de `line` pixels de rendu), il déborde de line / 2 px du
 * repère à l'extérieur de la silhouette ; il est posé sous le corps, donc ne mange pas la colombe.
 */
object ColombePistes {
    const val RAYON = 201.0
    const val LIGNES_INTERIEURES = 3.5

    private class Piece(val role: String, val contour: DoubleArray, val trous: List<DoubleArray>)
    private val pieces = mutableListOf<Piece>()
    private val groupes = mutableListOf<DoubleArray>()
    private var silhouette = DoubleArray(0)
    private val cx: Double; private val cy: Double; private val k: Double

    init {
        fun points(t: List<String>, i0: Int): Pair<DoubleArray, Int> {
            val n = t[i0].toInt(); return DoubleArray(2 * n) { t[i0 + 1 + it].toDouble() } to i0 + 1 + 2 * n
        }
        // Lignes lues : D (pièces), S (silhouette), G (groupes). Ignorées : F, R, C (rameau), M, B, O.
        for (ligne in FairePartDonnees.colombe().lines()) {
            val t = ligne.trim().split(' '); if (t.size < 2) continue
            when (t[0]) {
                "D" -> {
                    var (ext, i) = points(t, 2); val trous = mutableListOf<DoubleArray>()
                    while (i < t.size && t[i] == "|") { val (h, j) = points(t, i + 1); trous += h; i = j }
                    pieces += Piece(t[1], ext, trous)
                }
                "S" -> silhouette = points(t, 1).first
                "G" -> groupes += points(t, 2).first
            }
        }
        val c = cercleMinimal(silhouette)
        cx = c[0]; cy = c[1]; k = RAYON / c[2]
    }

    /** Plus petit cercle contenant les points (Welzl, ordre de parcours fixe) : [cx, cy, r]. */
    private fun cercleMinimal(p: DoubleArray): DoubleArray {
        val n = p.size / 2
        val ordre = (0 until n).shuffled(kotlin.random.Random(1))
        val xs = DoubleArray(n) { p[2 * ordre[it]] }; val ys = DoubleArray(n) { p[2 * ordre[it] + 1] }
        fun dedans(c: DoubleArray, i: Int) = hypot(xs[i] - c[0], ys[i] - c[1]) <= c[2] + 1e-9
        fun deux(i: Int, j: Int) = doubleArrayOf((xs[i] + xs[j]) / 2, (ys[i] + ys[j]) / 2, hypot(xs[i] - xs[j], ys[i] - ys[j]) / 2)
        fun trois(i: Int, j: Int, q: Int): DoubleArray {
            val ax = xs[i]; val ay = ys[i]; val bx = xs[j]; val by = ys[j]; val qx = xs[q]; val qy = ys[q]
            val d = 2 * (ax * (by - qy) + bx * (qy - ay) + qx * (ay - by))
            if (abs(d) < 1e-12) return listOf(deux(i, j), deux(i, q), deux(j, q)).maxBy { it[2] }
            val ux = ((ax * ax + ay * ay) * (by - qy) + (bx * bx + by * by) * (qy - ay) + (qx * qx + qy * qy) * (ay - by)) / d
            val uy = ((ax * ax + ay * ay) * (qx - bx) + (bx * bx + by * by) * (ax - qx) + (qx * qx + qy * qy) * (bx - ax)) / d
            return doubleArrayOf(ux, uy, hypot(ax - ux, ay - uy))
        }
        var c = doubleArrayOf(xs[0], ys[0], 0.0)
        for (i in 1 until n) if (!dedans(c, i)) {
            c = doubleArrayOf(xs[i], ys[i], 0.0)
            for (j in 0 until i) if (!dedans(c, j)) { c = deux(i, j); for (q in 0 until j) if (!dedans(c, q)) c = trois(i, j, q) }
        }
        return c
    }

    private fun chemin(p: DoubleArray): Path2D.Double {
        val path = Path2D.Double(); val n = p.size / 2
        for (i in 0 until n) {
            val x = RepereMug.F[0] + k * (p[2 * i] - cx); val y = RepereMug.F[1] + k * (p[2 * i + 1] - cy)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.closePath(); return path
    }

    fun dessiner(g: Graphics2D, lead: String, line: Double, corps: String) {
        val plomb = Rgb.hex(lead).awt(); val iv = Rgb.hex(corps).awt()
        val sil = chemin(silhouette)
        g.color = plomb; g.fill(sil)
        g.stroke = BasicStroke(line.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(sil)
        for (p in pieces) {
            val f = chemin(p.contour); f.windingRule = Path2D.WIND_EVEN_ODD
            for (t in p.trous) f.append(chemin(t), false)
            g.color = if (p.role == "eye") plomb else iv; g.fill(f)
        }
        g.color = plomb; g.stroke = BasicStroke(LIGNES_INTERIEURES.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        val oldClip = g.clip; g.clip(sil)
        for (p in pieces) if (p.role != "eye") g.draw(chemin(p.contour))
        for (gr in groupes) g.draw(chemin(gr))
        g.clip = oldClip
    }
}

// ================================================================== pistes

/** Une piste : fond, formes, colombe. Les couleurs de chaque piste sont réunies dans sa palette. */
abstract class PisteMug(val id: String, val fichier: String, val contour: String, val epaisseurContour: Double) {
    var lineScale = 1.0
    /** Vrai si la piste a des traits très fins : le programme exporte aussi une variante à lineScale = 1,5. */
    open val varianteTraitsEpais = false
    /** Calcule le fond (pixel par pixel ou uni) dans la toile de rendu. */
    abstract fun fond(t: ToileMug)
    /** Pose les formes sur le fond (avant la colombe). */
    open fun formes(k: DessinMug) {}

    /** Rendu complet en 5400 × 2100, colombe comprise. */
    fun rendre(): BufferedImage {
        val t = ToileMug(); fond(t)
        val img = t.image()
        val k = DessinMug(img, contour, lineScale)
        formes(k)
        k.colombe(epaisseurContour)
        return img
    }
}

// ================================================================== export

object ExportPistes {
    /** Réduction 2 × 2 par moyenne (cv2.INTER_AREA, facteur entier) : (a + b + c + d + 2) / 4. */
    fun reduire2x(source: BufferedImage): BufferedImage {
        val img = enRgb(source)
        val w = img.width / 2; val h = img.height / 2
        val src = (img.raster.dataBuffer as java.awt.image.DataBufferInt).data
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val dst = (out.raster.dataBuffer as java.awt.image.DataBufferInt).data
        IntStream.range(0, h).parallel().forEach { j ->
            for (i in 0 until w) {
                val a = src[2 * j * img.width + 2 * i]; val b = src[2 * j * img.width + 2 * i + 1]
                val c = src[(2 * j + 1) * img.width + 2 * i]; val d = src[(2 * j + 1) * img.width + 2 * i + 1]
                var v = 0
                for (sh in intArrayOf(16, 8, 0)) {
                    val m = (((a shr sh) and 255) + ((b shr sh) and 255) + ((c shr sh) and 255) + ((d shr sh) and 255) + 2) / 4
                    v = v or (m shl sh)
                }
                dst[j * w + i] = v
            }
        }
        return out
    }

    /** Copie en TYPE_INT_RGB si besoin (les PNG lus par ImageIO sont souvent en octets). */
    fun enRgb(img: BufferedImage): BufferedImage {
        if (img.type == BufferedImage.TYPE_INT_RGB) return img
        val out = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        return out
    }

    /** PNG sRGB 8 bits, résolution inscrite (300 ppp pour 2700 px, 600 ppp pour 5400 px : même taille imprimée). */
    fun ecrirePng(img: BufferedImage, fichier: File, ppp: Int) {
        fichier.parentFile?.mkdirs()
        val writer = ImageIO.getImageWritersByFormatName("png").next()
        val param = writer.defaultWriteParam
        val meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img), param)
        val ppm = (ppp / 0.0254).roundToInt().toString()
        val phys = IIOMetadataNode("pHYs").apply {
            setAttribute("pixelsPerUnitXAxis", ppm); setAttribute("pixelsPerUnitYAxis", ppm); setAttribute("unitSpecifier", "meter")
        }
        meta.mergeTree("javax_imageio_png_1.0", IIOMetadataNode("javax_imageio_png_1.0").apply { appendChild(phys) })
        fichier.delete()
        javax.imageio.stream.FileImageOutputStream(fichier).use { out -> writer.output = out; writer.write(null, IIOImage(img, null, meta), param) }
        writer.dispose()
    }
}

// ================================================================== comparaison avec la référence

object ComparaisonPistes {
    /** Rayon autour de F exclu de la comparaison (colombe de 201 px et son contour). */
    const val RAYON_COLOMBE = 215.0

    class Resultat(val moyenne: Double, val part2: Double, val part16: Double, val part64: Double)

    /**
     * Compare l'image (2700 × 1050) à la référence, zone de la colombe exclue. Écrit une planche : référence,
     * rendu, puis écarts (gris : |écart| × 4 ; rouge : écart de plus de 64 niveaux ; zone exclue en vert sombre).
     */
    fun comparer(img: BufferedImage, ref: BufferedImage, planche: File, titre: String): Resultat {
        val w = RepereMug.W; val h = RepereMug.H
        val ecarts = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        var somme = 0.0; var n = 0L; var n2 = 0L; var n16 = 0L; var n64 = 0L
        for (y in 0 until h) for (x in 0 until w) {
            if (hypot(x + 0.5 - RepereMug.F[0], y + 0.5 - RepereMug.F[1]) < RAYON_COLOMBE) { ecarts.setRGB(x, y, 0x1E3A2A); continue }
            val a = img.getRGB(x, y); val b = ref.getRGB(x, y)
            var d = 0
            for (sh in intArrayOf(16, 8, 0)) d = max(d, abs(((a shr sh) and 255) - ((b shr sh) and 255)))
            somme += d; n++
            if (d > 2) n2++; if (d > 16) n16++; if (d > 64) n64++
            ecarts.setRGB(x, y, if (d > 64) 0xFF2020 else { val v = min(255, d * 4); (v shl 16) or (v shl 8) or v })
        }
        val res = Resultat(somme / n, 100.0 * n2 / n, 100.0 * n16 / n, 100.0 * n64 / n)
        // planche : trois images de 1350 × 525 l'une sous l'autre
        val l = 1350; val hh = 525
        val p = BufferedImage(l + 60, 3 * hh + 220, BufferedImage.TYPE_INT_RGB); val g = p.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0xF4F1EC); g.fillRect(0, 0, p.width, p.height)
        g.color = Color(0x222222); g.font = Font("Serif", Font.PLAIN, 22)
        val legendes = listOf("Référence", "Rendu Kotlin", "Écarts (|écart| × 4 ; rouge : plus de 64 niveaux ; colombe exclue)")
        for ((i, im) in listOf(ref, img, ecarts).withIndex()) {
            val y0 = 50 + i * (hh + 55)
            g.drawString("$titre — ${legendes[i]}", 30, y0 - 12)
            g.drawImage(ExportPistes.reduire2x(im), 30, y0, null)
        }
        g.dispose()
        ExportPistes.ecrirePng(p, planche, 150)
        return res
    }
}

// ================================================================== bruit de valeur

/**
 * Bruit de valeur lissé, déterministe (hachage entier), pour des grains plus fins que ceux de bruits.txt.
 * Défini à l'origine pour le lapis-lazuli ; sert aussi à la labradorite.
 * `echelle` : taille d'une maille en px du repère ; `cle` : distingue les champs.
 */
object GrainLapis {
    private fun h(i: Int, j: Int, cle: Int): Double {
        var x = i * 374761393 + j * 668265263 + cle * 1442695041
        x = (x xor (x ushr 13)) * 1274126177; x = x xor (x ushr 16)
        return (x and 0xFFFFFF) / 16777215.0
    }
    fun at(x: Double, y: Double, echelle: Double, cle: Int): Double {
        val u = x / echelle; val v = y / echelle
        val i = floor(u).toInt(); val j = floor(v).toInt()
        val fu = u - i; val fv = v - j
        val su = fu * fu * (3 - 2 * fu); val sv = fv * fv * (3 - 2 * fv)
        val a = h(i, j, cle) + (h(i + 1, j, cle) - h(i, j, cle)) * su
        val b = h(i, j + 1, cle) + (h(i + 1, j + 1, cle) - h(i, j + 1, cle)) * su
        return a + (b - a) * sv
    }
    /** Somme de quatre octaves (échelle, échelle/2,2…), normalisée vers 0..1. */
    fun fbm(x: Double, y: Double, echelle: Double, cle: Int): Double {
        var s = 0.0; var amp = 1.0; var tot = 0.0; var e = echelle
        for (o in 0 until 4) { s += amp * at(x, y, e, cle + 17 * o); tot += amp; amp *= 0.55; e /= 2.2 }
        return s / tot
    }
}

// ================================================================== programme

object MugPistesProgramme {
    /** Pistes disponibles, dans l'ordre du brief. */
    /**
     * Décors exportés (liste réduite le 31 décembre 2026) : la Nuit d'encre et les trois décors « pierre » retenus.
     * Les explorations (pistes portées de l'esquisse, minérales, essais) sont archivées hors de src/main/kotlin.
     */
    val pistes: List<() -> PisteMug> = listOf<() -> PisteMug>({ PisteNuitSertie() }) + DecorsRetenus.tous()

    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = File(args.getOrNull(0) ?: "exports/mug-pistes")
        val references = File(args.getOrNull(1) ?: "references")
        // facultatif : noms de fichiers des pistes à calculer (par exemple 08_lapis_poli) ; sinon toutes
        val choix = args.drop(2).toSet()
        for (fabrique in pistes) {
            val t0 = System.currentTimeMillis()
            val piste = fabrique()
            if (choix.isNotEmpty() && piste.fichier !in choix) continue
            val rendu = piste.rendre()
            val image = ExportPistes.reduire2x(rendu)
            ExportPistes.ecrirePng(image, File(dossier, "${piste.fichier}.png"), 300)
            ExportPistes.ecrirePng(rendu, File(dossier, "${piste.fichier}_2x.png"), 600)
            if (piste.varianteTraitsEpais) {   // variante aux traits fins épaissis (1,5 ×), à juger sur échantillon
                val v = fabrique(); v.lineScale = 1.5
                ExportPistes.ecrirePng(ExportPistes.reduire2x(v.rendre()), File(dossier, "${piste.fichier}_traits15.png"), 300)
            }
            var ligne = "${piste.id} : ${(System.currentTimeMillis() - t0) / 1000.0} s"
            val ref = File(references, "${piste.fichier}.png")
            if (ref.exists()) {
                val r = ComparaisonPistes.comparer(image, ImageIO.read(ref), File(dossier, "${piste.fichier}_comparaison.png"), piste.id)
                ligne += " ; écart moyen ${"%.2f".format(r.moyenne)} niveau(x), pixels à plus de 2 niveaux : ${"%.2f".format(r.part2)} %, " +
                        "plus de 16 : ${"%.2f".format(r.part16)} %, plus de 64 : ${"%.3f".format(r.part64)} %"
            }
            println(ligne)
        }
        println("Fichiers dans ${dossier.absolutePath}")
    }
}
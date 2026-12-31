/*
 * MugColombe.kt — mug « colombe » (demande de parrainage, Atelier Avelis) : décor de vitrail qui fait le tour
 * d'un mug Printful « White Glossy Mug » 11 oz (sublimation).
 *
 * Lancement dans IntelliJ : flèche verte dans la marge, à côté de `object MugColombeProgramme` (en bas du fichier).
 * Rendu sur le processeur (Java2D), sans fenêtre OpenRNDR, comme le faire-part. Sorties dans exports/mug-colombe/
 * (à la racine du projet).
 *
 * ÉTAPE 1 (21 déc. 2026) : la colombe d'origine du faire-part (sans hostie ni rameau) posée sur le disque sombre de
 * la face principale, avec deux centrages à comparer (CentrageColombe).
 *
 * Unités : le pixel du fichier de référence 2700 × 1050 (9 × 3,5 po à 300 ppp ; cote à confirmer sur le gabarit
 * Printful). Dans le rendu, tout est multiplié par s = hauteur / 1050 : la version 5400 × 2100 a la même géométrie.
 * Origine en haut à gauche, x vers la droite, y vers le bas.
 *
 * Aucun texte n'est dessiné : la question, le message et la signature sont des champs de personnalisation
 * Etsy / Printful. Le décor réserve seulement leur place (eau calme unie, disque ivoire du médaillon).
 *
 * La colombe est lue dans FairePartDonnees.colombe() (pièces vectorielles, silhouette, contours des groupes). Le
 * rameau (feuilles, tige, bouts de tige) n'est pas lu. Aucun fichier existant n'est modifié.
 */

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// ================================================================== palettes (sRGB, brief du 21 déc. 2026)

/** Couleurs en hexadécimal sRGB : Java2D les lit telles quelles (pas de confusion linéaire / sRGB). */
enum class MugPalette(
    val nom: String,
    val raysDark: List<String>,
    val mid: List<String>,
    val pale: List<String>,
    val ochre: String,
    val waves: List<String>,      // wave1 (claire), wave2, wave3
    val deep: String,
    val plomb: String
) {
    GODMOTHER_BLUE("godmother – bleu nuit",
        listOf("#1E2D61", "#263A78"), listOf("#2E5C9A", "#3A6BAA"), listOf("#7FA8D9", "#A9C6E6"), "#D9A441",
        listOf("#A9C6E6", "#4F86C4", "#2E5C9A"), "#16214A", "#141419"),
    GODFATHER_GREEN("godfather – vert forêt",
        listOf("#1F4D33", "#285C40"), listOf("#3C7A4E", "#4A8A5B"), listOf("#7FB069", "#A8CB95"), "#D9A441",
        listOf("#9CCFC4", "#3F938A", "#24706C"), "#133A30", "#141419");
}

/** Couleurs de la colombe (brief, section 6) : trois ivoires, bec en ocre. */
object CouleursColombe {
    const val IVOIRE = "#F2E8CE"
    const val IVOIRE_CLAIR = "#F7EFDD"
    const val IVOIRE_SOMBRE = "#EBE0C2"
    const val BEC = "#D9A441"
}

/**
 * Point de la colombe placé au centre des rayons C.
 * - CORPS : centre de gravité de la pièce du corps (demande du brief). La silhouette est très étendue vers la gauche
 *   (queue, ailes) : la colombe est alors petite et décalée à gauche du centre de la face.
 * - SILHOUETTE : centre du plus petit cercle qui contient la silhouette (il tombe à la racine de l'aile, à
 *   l'intérieur de la colombe) : la colombe peut être plus grande et reste centrée dans le disque.
 */
enum class CentrageColombe { CORPS, SILHOUETTE }

// ================================================================== configuration

data class MugWrapConfig(
    val widthPx: Int = 2700,
    val heightPx: Int = 1050,
    val seed: Long = 7L,
    val palette: MugPalette = MugPalette.GODMOTHER_BLUE,
    // repère (unités de référence : hauteur 1050)
    val frontCenterX: Double = 2104.0,
    val backCenterX: Double = 596.0,
    val faceHalfWidth: Double = 377.0,            // ±45° autour du centre d'une face
    // rayons
    val rayCenterY: Double = 330.0,
    val rayCount: Int = 32,
    val rayJitter: Double = 0.15,
    val ringRadii: List<Double> = listOf(318.0, 470.0, 720.0, 1000.0, 1330.0, 1720.0, 2200.0),
    // colombe
    val centrage: CentrageColombe = CentrageColombe.SILHOUETTE,
    val doveRotationDeg: Double = 0.0,            // 0 = dessin d'origine ; positif = sens horaire
    val doveMirror: Boolean = false,
    val doveMaxWidth: Double = 600.0,
    val doveMaxHeight: Double = 480.0,
    val doveZoneTop: Double = 60.0,
    val doveZoneBottom: Double = 570.0,
    val doveDiscMargin: Double = 15.0,            // entre le bout des ailes (plomb compris) et le bord du disque sombre
    // médaillon du dos
    val medallionCenterY: Double = 505.0,
    val medallionInnerRadius: Double = 345.0,
    val medallionOuterRadius: Double = 398.0,
    // verre
    val glassTextureStrength: Double = 0.5,
    // plombs (unités de référence ; 12 = environ 1 mm imprimé)
    val plombContourColombe: Double = 11.0,
    val plombGroupesColombe: Double = 7.0,
    val plombDetailsColombe: Double = 5.0,
    val plombRayons: Double = 7.0,
    val plombVagues: Double = 9.0,
    val plombMedaillon: Double = 11.0
) {
    /** Facteur d'échelle du rendu : 1 pour 2700 × 1050, 2 pour 5400 × 2100. */
    val s: Double get() = heightPx / 1050.0

    init {
        require(kotlin.math.abs(widthPx - 2700 * s) < 0.5) { "MugWrapConfig : le format doit rester 2700 × 1050 (ou un multiple exact)" }
    }
}

// ================================================================== la colombe du faire-part

/** La colombe « Harmonie » du faire-part, en unités de sa vignette d'origine (516 × 420 u), sans le rameau. */
object ColombeMug {
    class Piece(val role: String, val contour: DoubleArray, val trous: List<DoubleArray>)

    val pieces: List<Piece>
    val silhouette: DoubleArray
    val groupes: List<DoubleArray>

    init {
        val pcs = mutableListOf<Piece>(); val grp = mutableListOf<DoubleArray>(); var sil = DoubleArray(0)
        fun points(t: List<String>, i0: Int): Pair<DoubleArray, Int> {
            val n = t[i0].toInt(); return DoubleArray(2 * n) { t[i0 + 1 + it].toDouble() } to i0 + 1 + 2 * n
        }
        // Lignes lues : D (pièces), S (silhouette), G (groupes). Lignes ignorées : F, R, C (rameau), M, B, O.
        for (ligne in FairePartDonnees.colombe().lines()) {
            val t = ligne.trim().split(' '); if (t.size < 2) continue
            when (t[0]) {
                "D" -> {
                    var (ext, i) = points(t, 2); val trous = mutableListOf<DoubleArray>()
                    while (i < t.size && t[i] == "|") { val (h, j) = points(t, i + 1); trous += h; i = j }
                    pcs += Piece(t[1], ext, trous)
                }
                "S" -> sil = points(t, 1).first
                "G" -> grp += points(t, 2).first
            }
        }
        pieces = pcs; silhouette = sil; groupes = grp
    }

    /** Centre de gravité (surface) d'un polygone. */
    fun centroide(p: DoubleArray): DoubleArray {
        var a = 0.0; var cx = 0.0; var cy = 0.0; val n = p.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n; val c = p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1]
            a += c; cx += (p[2 * i] + p[2 * j]) * c; cy += (p[2 * i + 1] + p[2 * j + 1]) * c
        }
        return doubleArrayOf(cx / (3 * a), cy / (3 * a))
    }

    /** Plus petit cercle contenant les points (algorithme de Welzl, ordre de parcours fixe) : [cx, cy, r]. */
    fun cercleMinimal(p: DoubleArray): DoubleArray {
        val n = p.size / 2
        val ordre = (0 until n).shuffled(Random(1))
        val xs = DoubleArray(n) { p[2 * ordre[it]] }; val ys = DoubleArray(n) { p[2 * ordre[it] + 1] }
        fun dedans(c: DoubleArray, i: Int) = hypot(xs[i] - c[0], ys[i] - c[1]) <= c[2] + 1e-9
        fun deux(i: Int, j: Int) = doubleArrayOf((xs[i] + xs[j]) / 2, (ys[i] + ys[j]) / 2, hypot(xs[i] - xs[j], ys[i] - ys[j]) / 2)
        fun trois(i: Int, j: Int, k: Int): DoubleArray {
            val ax = xs[i]; val ay = ys[i]; val bx = xs[j]; val by = ys[j]; val cx = xs[k]; val cy = ys[k]
            val d = 2 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by))
            if (kotlin.math.abs(d) < 1e-12) return listOf(deux(i, j), deux(i, k), deux(j, k)).maxBy { it[2] }
            val ux = ((ax * ax + ay * ay) * (by - cy) + (bx * bx + by * by) * (cy - ay) + (cx * cx + cy * cy) * (ay - by)) / d
            val uy = ((ax * ax + ay * ay) * (cx - bx) + (bx * bx + by * by) * (ax - cx) + (cx * cx + cy * cy) * (bx - ax)) / d
            return doubleArrayOf(ux, uy, hypot(ax - ux, ay - uy))
        }
        var c = doubleArrayOf(xs[0], ys[0], 0.0)
        for (i in 1 until n) if (!dedans(c, i)) {
            c = doubleArrayOf(xs[i], ys[i], 0.0)
            for (j in 0 until i) if (!dedans(c, j)) {
                c = deux(i, j)
                for (k in 0 until j) if (!dedans(c, k)) c = trois(i, j, k)
            }
        }
        return c
    }

    /** Point d'ancrage (unités de la vignette) selon le centrage. */
    fun ancre(centrage: CentrageColombe): DoubleArray = when (centrage) {
        CentrageColombe.CORPS -> centroide(pieces.first { it.role == "body" }.contour)
        CentrageColombe.SILHOUETTE -> cercleMinimal(silhouette).copyOf(2)
    }
}

/**
 * Placement de la colombe : u (unités de la vignette) → pixels de référence.
 * k = échelle retenue (la plus grande qui respecte toutes les contraintes du brief) ; limite = contrainte qui décide.
 */
class PlacementColombe(val cfg: MugWrapConfig) {
    val ancre = ColombeMug.ancre(cfg.centrage)
    private val cx = cfg.frontCenterX; private val cy = cfg.rayCenterY
    private val ca = cos(cfg.doveRotationDeg * PI / 180); private val sa = sin(cfg.doveRotationDeg * PI / 180)

    /** Point de la vignette, relatif à l'ancre, après miroir et rotation (avant mise à l'échelle). */
    private fun relatif(x: Double, y: Double): DoubleArray {
        var dx = x - ancre[0]; val dy = y - ancre[1]
        if (cfg.doveMirror) dx = -dx
        return doubleArrayOf(dx * ca - dy * sa, dx * sa + dy * ca)
    }

    val k: Double
    val limite: String
    /** Emprise de la silhouette (plomb compris), en pixels de référence : xmin, ymin, xmax, ymax. */
    val emprise: DoubleArray
    /** Distance minimale entre la silhouette (plomb compris) et le bord du disque sombre. */
    val margeDisque: Double

    init {
        val sil = ColombeMug.silhouette; val n = sil.size / 2
        var x0 = 1e9; var y0 = 1e9; var x1 = -1e9; var y1 = -1e9; var rmax = 0.0
        for (i in 0 until n) {
            val r = relatif(sil[2 * i], sil[2 * i + 1])
            x0 = min(x0, r[0]); y0 = min(y0, r[1]); x1 = max(x1, r[0]); y1 = max(y1, r[1]); rmax = max(rmax, hypot(r[0], r[1]))
        }
        val e = cfg.plombContourColombe / 2
        val r0 = cfg.ringRadii[0]
        val limites = linkedMapOf(
            "disque sombre (marge de ${fmt(cfg.doveDiscMargin)} px)" to (r0 - cfg.doveDiscMargin - e) / rmax,
            "largeur maximale (${fmt(cfg.doveMaxWidth)} px)" to (cfg.doveMaxWidth - 2 * e) / (x1 - x0),
            "hauteur maximale (${fmt(cfg.doveMaxHeight)} px)" to (cfg.doveMaxHeight - 2 * e) / (y1 - y0),
            "haut de la zone (y = ${fmt(cfg.doveZoneTop)})" to if (y0 < 0) (cy - cfg.doveZoneTop - e) / -y0 else Double.MAX_VALUE,
            "bas de la zone (y = ${fmt(cfg.doveZoneBottom)})" to if (y1 > 0) (cfg.doveZoneBottom - cy - e) / y1 else Double.MAX_VALUE,
            "face principale (±${fmt(cfg.faceHalfWidth)} px)" to min(
                if (x0 < 0) (cfg.faceHalfWidth - e) / -x0 else Double.MAX_VALUE,
                if (x1 > 0) (cfg.faceHalfWidth - e) / x1 else Double.MAX_VALUE)
        )
        val (nom, kk) = limites.minBy { it.value }
        k = kk; limite = nom
        emprise = doubleArrayOf(cx + k * x0 - e, cy + k * y0 - e, cx + k * x1 + e, cy + k * y1 + e)
        margeDisque = r0 - (k * rmax + e)
    }

    /** Transforme un contour de la vignette en chemin Java2D (pixels de référence). */
    fun chemin(p: DoubleArray, ferme: Boolean = true): Path2D.Double {
        val path = Path2D.Double(); val n = p.size / 2
        for (i in 0 until n) {
            val r = relatif(p[2 * i], p[2 * i + 1]); val x = cx + k * r[0]; val y = cy + k * r[1]
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        if (ferme) path.closePath()
        return path
    }

    fun forme(piece: ColombeMug.Piece): Path2D.Double {
        val f = chemin(piece.contour); f.windingRule = Path2D.WIND_EVEN_ODD
        for (t in piece.trous) f.append(chemin(t), false)
        return f
    }
}

// ================================================================== rayons

object RayonsMug {
    /**
     * Angles des limites des rayons : secteurs égaux, chaque limite décalée d'au plus ±jitter × secteur moyen ;
     * tirage recommencé tant qu'un secteur est plus étroit que la moitié de la moyenne. Même règle que
     * RayFieldCompositionSystem.rayAngles (RayField.kt), recopiée ici pour ne pas modifier ce fichier.
     */
    fun angles(count: Int, jitter: Double, random: Random): List<Double> {
        val step = 2 * PI / count
        val start = random.nextDouble(0.0, step)
        while (true) {
            val a = (0 until count).map { i -> start + i * step + (if (jitter > 0) random.nextDouble(-jitter, jitter) else 0.0) * step }
            val etroit = a.indices.minOf { i -> (if (i + 1 < count) a[i + 1] else a[0] + 2 * PI) - a[i] }
            if (etroit >= 0.5 * step) return a
        }
    }
}

// ================================================================== rendu

object MugRendu {
    fun couleur(hex: String): Color = Color(hex.removePrefix("#").toInt(16))

    fun toile(cfg: MugWrapConfig, fond: String? = null): Pair<BufferedImage, Graphics2D> {
        val img = BufferedImage(cfg.widthPx, cfg.heightPx, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.transform = AffineTransform.getScaleInstance(cfg.s, cfg.s)
        if (fond != null) { g.color = couleur(fond); g.fill(java.awt.Rectangle(0, 0, 2700, 1050)) }
        return img to g
    }

    fun plomb(epaisseur: Double) = BasicStroke(epaisseur.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)

    /** Étape 1 : disque sombre en secteurs (deux tons alternés), plombs des rayons et du cercle. */
    fun disqueSombre(g: Graphics2D, cfg: MugWrapConfig, angles: List<Double>) {
        val cx = cfg.frontCenterX; val cy = cfg.rayCenterY; val r0 = cfg.ringRadii[0]
        val pal = cfg.palette
        for (i in angles.indices) {
            val a0 = angles[i]; val a1 = if (i + 1 < angles.size) angles[i + 1] else angles[0] + 2 * PI
            val p = Path2D.Double(); p.moveTo(cx, cy)
            val n = 24
            for (k in 0..n) { val a = a0 + (a1 - a0) * k / n; p.lineTo(cx + r0 * cos(a), cy + r0 * sin(a)) }
            p.closePath()
            g.color = couleur(pal.raysDark[i % 2]); g.fill(p)
        }
        g.color = couleur(pal.plomb); g.stroke = plomb(cfg.plombRayons)
        for (a in angles) g.draw(Line2D.Double(cx, cy, cx + r0 * cos(a), cy + r0 * sin(a)))
        g.draw(Ellipse2D.Double(cx - r0, cy - r0, 2 * r0, 2 * r0))
    }

    /** Couleur d'une pièce de la colombe selon son rôle (choix de Claude, à valider : voir l'analyse de l'étape 1). */
    private fun couleurPiece(role: String, rang: Int): String = when (role) {
        "beak" -> CouleursColombe.BEC
        "eye" -> "PLOMB"
        "body", "tail" -> CouleursColombe.IVOIRE
        "wing" -> if (rang % 2 == 0) CouleursColombe.IVOIRE_CLAIR else CouleursColombe.IVOIRE
        "band" -> CouleursColombe.IVOIRE_CLAIR
        else -> CouleursColombe.IVOIRE_SOMBRE           // covert (couvertures), wingFar (aile lointaine)
    }

    /** La colombe : pièces ivoire, puis plombs hiérarchisés (détails, groupes, silhouette), puis l'œil. */
    fun colombe(g: Graphics2D, cfg: MugWrapConfig, pl: PlacementColombe) {
        val plombC = couleur(cfg.palette.plomb)
        var rangAile = 0
        for (p in ColombeMug.pieces) {
            val c = couleurPiece(p.role, if (p.role == "wing") rangAile++ else 0)
            g.color = if (c == "PLOMB") plombC else couleur(c)
            g.fill(pl.forme(p))
        }
        g.color = plombC
        g.stroke = plomb(cfg.plombDetailsColombe)
        for (p in ColombeMug.pieces) if (p.role != "eye") g.draw(pl.forme(p))
        g.stroke = plomb(cfg.plombGroupesColombe)
        for (gr in ColombeMug.groupes) g.draw(pl.chemin(gr))
        g.stroke = plomb(cfg.plombContourColombe)
        g.draw(pl.chemin(ColombeMug.silhouette))
        for (p in ColombeMug.pieces) if (p.role == "eye") g.fill(pl.forme(p))
    }

    fun etape1(cfg: MugWrapConfig): BufferedImage {
        val (img, g) = toile(cfg, "#E9E4DC")
        val angles = RayonsMug.angles(cfg.rayCount, cfg.rayJitter, Random(cfg.seed))
        disqueSombre(g, cfg, angles)
        colombe(g, cfg, PlacementColombe(cfg))
        g.dispose()
        return img
    }
}

// ================================================================== aperçus et contrôles

object MugControles {
    /** Aperçu cylindrique d'une face : u de −R à R (référence), x = xCentre + R·asin(u/R) ; blanc hors du fichier. */
    fun apercuCylindrique(img: BufferedImage, cfg: MugWrapConfig, xCentre: Double, rayon: Double = 480.0): BufferedImage {
        val s = cfg.s; val l = (2 * rayon * s).roundToInt(); val h = img.height
        val out = BufferedImage(l, h, BufferedImage.TYPE_INT_RGB)
        for (i in 0 until l) {
            val u = (i + 0.5) / s - rayon
            val x = (xCentre + rayon * asin((u / rayon).coerceIn(-1.0, 1.0))) * s - 0.5
            val x0 = floor(x).toInt(); val f = x - x0
            for (y in 0 until h) {
                fun px(xx: Int) = if (xx in 0 until img.width) img.getRGB(xx, y) else 0xFFFFFFFF.toInt()
                val a = px(x0); val b = px(x0 + 1)
                fun m(sh: Int) = (((a shr sh) and 255) * (1 - f) + ((b shr sh) and 255) * f).roundToInt()
                out.setRGB(i, y, (m(16) shl 16) or (m(8) shl 8) or m(0))
            }
        }
        return out
    }

    fun reduire(img: BufferedImage, largeur: Int): BufferedImage {
        // réductions successives par moitié (qualité correcte sans bibliothèque), puis taille exacte
        var cur = img
        while (cur.width / 2 >= largeur) cur = redim(cur, cur.width / 2, (cur.height / 2.0).roundToInt())
        return redim(cur, largeur, (img.height * largeur.toDouble() / img.width).roundToInt())
    }

    private fun redim(img: BufferedImage, l: Int, h: Int): BufferedImage {
        val out = BufferedImage(l, h, BufferedImage.TYPE_INT_RGB); val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.drawImage(img, 0, 0, l, h, null); g.dispose(); return out
    }

    /** Niveaux de gris (luminance relative WCAG, ramenée en sRGB pour l'affichage). */
    fun gris(img: BufferedImage): BufferedImage {
        val out = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val c = img.getRGB(x, y)
            val l = luminance((c shr 16) and 255, (c shr 8) and 255, c and 255)
            val v = (255 * (if (l <= 0.0031308) 12.92 * l else 1.055 * l.pow(1 / 2.4) - 0.055)).roundToInt().coerceIn(0, 255)
            out.setRGB(x, y, (v shl 16) or (v shl 8) or v)
        }
        return out
    }

    private fun lin(c: Int): Double { val v = c / 255.0; return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
    fun luminance(r: Int, g: Int, b: Int) = 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    fun luminance(hex: String): Double { val v = hex.removePrefix("#").toInt(16); return luminance((v shr 16) and 255, (v shr 8) and 255, v and 255) }

    /** Rapport de contraste WCAG 2 entre deux couleurs. */
    fun contraste(a: String, b: String): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }
}

// ================================================================== fichiers

object MugFichiers {
    /** PNG sRGB avec résolution de 300 ppp inscrite (bloc pHYs). */
    fun ecrirePng(img: BufferedImage, fichier: File, ppp: Int = 300) {
        fichier.parentFile?.mkdirs()
        val writer = ImageIO.getImageWritersByFormatName("png").next()
        val param = writer.defaultWriteParam
        val meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img), param)
        val ppm = (ppp / 0.0254).roundToInt().toString()
        val phys = IIOMetadataNode("pHYs").apply {
            setAttribute("pixelsPerUnitXAxis", ppm); setAttribute("pixelsPerUnitYAxis", ppm); setAttribute("unitSpecifier", "meter")
        }
        val racine = IIOMetadataNode("javax_imageio_png_1.0").apply { appendChild(phys) }
        meta.mergeTree("javax_imageio_png_1.0", racine)
        fichier.delete()   // FileImageOutputStream ne tronque pas un fichier existant
        javax.imageio.stream.FileImageOutputStream(fichier).use { out ->
            writer.output = out; writer.write(null, IIOImage(img, null, meta), param)
        }
        writer.dispose()
    }
}

private fun fmt(v: Double) = if (v == floor(v)) v.toInt().toString() else "%.1f".format(v)

// ================================================================== programme

object MugColombeProgramme {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = File(args.getOrNull(0) ?: "exports/mug-colombe")
        val t0 = System.currentTimeMillis()
        val versions = CentrageColombe.values().map { MugWrapConfig(centrage = it) }
        val faces = mutableListOf<BufferedImage>(); val vignettes = mutableListOf<BufferedImage>(); val gris = mutableListOf<BufferedImage>()
        for (cfg in versions) {
            val pl = PlacementColombe(cfg)
            val img = MugRendu.etape1(cfg)
            MugFichiers.ecrirePng(img, File(dossier, "etape1_${cfg.centrage.name.lowercase()}_2700x1050.png"))
            val x0 = ((cfg.frontCenterX - cfg.faceHalfWidth) * cfg.s).roundToInt(); val l = (2 * cfg.faceHalfWidth * cfg.s).roundToInt()
            faces += img.getSubimage(x0, 0, l, img.height)
            val cyl = MugControles.apercuCylindrique(img, cfg, cfg.frontCenterX)
            vignettes += MugControles.reduire(cyl, 300); gris += MugControles.gris(vignettes.last())
            val e = pl.emprise
            println("— Centrage ${cfg.centrage} : ancre (${fmt(pl.ancre[0])} ; ${fmt(pl.ancre[1])}) u, échelle ${"%.3f".format(pl.k)} px/u")
            println("  colombe : ${fmt(e[2] - e[0])} × ${fmt(e[3] - e[1])} px (plomb compris), x de ${fmt(e[0])} à ${fmt(e[2])}, y de ${fmt(e[1])} à ${fmt(e[3])}")
            println("  contrainte qui décide : ${pl.limite} ; marge au bord du disque : ${fmt(pl.margeDisque)} px")
            println("  décalage du centre de l'emprise par rapport à x = ${fmt(cfg.frontCenterX)} : ${fmt((e[0] + e[2]) / 2 - cfg.frontCenterX)} px")
        }
        val pal = MugPalette.GODMOTHER_BLUE
        println("Contraste ivoire le plus sombre / ton clair du disque : ${"%.2f".format(MugControles.contraste(CouleursColombe.IVOIRE_SOMBRE, pal.raysDark[1]))}")
        // planche : faces à plat (moitié de la taille), puis vignettes cylindriques de 300 px en couleur et en gris
        val fl = faces[0].width / 2; val fh = faces[0].height / 2
        val L = 40 + 2 * (fl + 300 + 60) + 40; val H = 90 + max(fh, 2 * 300 * 1050 / 960 + 40) + 40
        val planche = BufferedImage(L, H, BufferedImage.TYPE_INT_RGB); val g = planche.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.color = Color(0xF4F1EC); g.fillRect(0, 0, L, H)
        g.font = Font("Serif", Font.PLAIN, 26); g.color = Color(0x222222)
        for ((i, cfg) in versions.withIndex()) {
            val ox = 40 + i * (fl + 300 + 60)
            val titre = if (cfg.centrage == CentrageColombe.CORPS) "1 · centre sur le corps" else "2 · centre au milieu de la silhouette"
            g.drawString(titre, ox, 50)
            g.drawImage(faces[i], ox, 80, fl, fh, null)
            g.drawImage(vignettes[i], ox + fl + 20, 80, null)
            g.drawImage(gris[i], ox + fl + 20, 80 + vignettes[i].height + 20, null)
        }
        g.font = Font("Serif", Font.PLAIN, 18)
        g.drawString("À gauche de chaque version : face principale à plat (±377 px), réduite de moitié. À droite : vignettes de 300 px en aperçu cylindrique, en couleur et en gris.", 40, H - 20)
        g.dispose()
        MugFichiers.ecrirePng(planche, File(dossier, "etape1_planche.png"))
        println("Fichiers dans ${dossier.absolutePath} (${(System.currentTimeMillis() - t0) / 1000.0} s)")
    }
}
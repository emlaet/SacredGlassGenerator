/*
 * FairePartOutils.kt — outils d'image du faire-part à la colombe (aucune dépendance hors de la JVM : java.awt et ImageIO).
 * Ils reproduisent les opérations des scripts Python qui ont servi aux rendus validés :
 *   - remplissage de polygones et tracé de plombs sans anticrénelage, sur une toile suréchantillonnée (×4) ;
 *   - rééchantillonnage séparable à la manière de Pillow (bicubique, Lanczos) ;
 *   - flou gaussien de Pillow (trois passes de flou en boîte) et de SciPy (noyau gaussien, bords en miroir) ;
 *   - transformée en distance euclidienne exacte (Felzenszwalb et Huttenlocher) ;
 *   - écriture d'un PNG avec sa résolution (300 ppp), pour une impression à 100 %.
 * Convention : un point (x, y) en pixels désigne le centre du pixel (x, y), comme dans Pillow.
 */

import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.AffineTransform
import java.awt.geom.Area
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.awt.image.DataBufferByte
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object FairePartOutils {

    // ------------------------------------------------------------------ couleurs
    /** "#RRGGBB" → composantes dans [0, 1]. */
    fun rvb(hex: String): FloatArray {
        val h = hex.removePrefix("#")
        return floatArrayOf(h.substring(0, 2).toInt(16) / 255f, h.substring(2, 4).toInt(16) / 255f, h.substring(4, 6).toInt(16) / 255f)
    }

    /** Toile RVB en flottants (valeurs 0..1), entrelacée. */
    class Toile(val l: Int, val h: Int, fond: FloatArray = floatArrayOf(1f, 1f, 1f)) {
        val p = FloatArray(l * h * 3).also { for (i in 0 until l * h) { it[3 * i] = fond[0]; it[3 * i + 1] = fond[1]; it[3 * i + 2] = fond[2] } }
        fun poser(i: Int, c: FloatArray) { p[3 * i] = c[0]; p[3 * i + 1] = c[1]; p[3 * i + 2] = c[2] }
        /** Quantification sur 8 bits par troncature, comme (clip(a, 0, 1)*255).astype(uint8). */
        fun quantifier() { for (k in p.indices) p[k] = floor(p[k].coerceIn(0f, 1f) * 255f) / 255f }
    }

    // ------------------------------------------------------------------ formes et masques
    /**
     * Chemin à partir de points (x0, y0, x1, y1, …), transformés par p → p·s + (dx, dy). Comme Pillow, les coordonnées
     * sont tronquées à l'entier avant le tracé (c'est ce qui a produit les rendus validés).
     */
    fun chemin(pts: DoubleArray, s: Double = 1.0, dx: Double = 0.0, dy: Double = 0.0, ferme: Boolean = true): Path2D.Double {
        val c = Path2D.Double(Path2D.WIND_EVEN_ODD)
        c.moveTo((pts[0] * s + dx).toInt().toDouble(), (pts[1] * s + dy).toInt().toDouble())
        var i = 2
        while (i < pts.size) { c.lineTo((pts[i] * s + dx).toInt().toDouble(), (pts[i + 1] * s + dy).toInt().toDouble()); i += 2 }
        if (ferme) c.closePath()
        return c
    }

    /** Polygone plein comme ImageDraw.polygon : intérieur et contour d'un pixel (les bords sont inclus). */
    fun polygone(pts: DoubleArray, s: Double = 1.0, dx: Double = 0.0, dy: Double = 0.0, trous: List<DoubleArray> = emptyList()): Shape {
        val c = chemin(pts, s, dx, dy); trous.forEach { c.append(chemin(it, s, dx, dy), false) }
        return Area(c).also { a ->
            a.add(Area(BasicStroke(1f).createStrokedShape(chemin(pts, s, dx, dy))))
            trous.forEach { a.subtract(Area(chemin(it, s, dx, dy))) }
        }
    }

    /** Masque d'une forme sur la fenêtre [x0, x0 + l) × [y0, y0 + h) de la toile (sans anticrénelage). */
    fun masque(forme: Shape, x0: Int, y0: Int, l: Int, h: Int): BooleanArray {
        val im = BufferedImage(max(l, 1), max(h, 1), BufferedImage.TYPE_BYTE_GRAY)
        val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.translate(0.5 - x0, 0.5 - y0)            // centre des pixels aux coordonnées entières, comme Pillow
        g.color = Color.WHITE; g.fill(forme); g.dispose()
        val d = (im.raster.dataBuffer as DataBufferByte).data
        return BooleanArray(l * h) { (d[it].toInt() and 0xFF) > 127 }
    }

    /** Trait d'épaisseur entière, extrémités franches et jonctions arrondies (ImageDraw.line(…, joint="curve")).
     *  Pillow centre un trait d'épaisseur paire un demi-pixel plus bas et plus à droite : même décalage ici. */
    fun trait(pts: DoubleArray, epaisseur: Int, s: Double = 1.0, dx: Double = 0.0, dy: Double = 0.0): Shape {
        val c = chemin(pts, s, dx, dy, ferme = false)
        if (epaisseur % 2 == 0) c.transform(AffineTransform.getTranslateInstance(0.5, 0.5))
        return BasicStroke(epaisseur.toFloat(), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND).createStrokedShape(c)
    }

    /** Peint une forme d'une couleur unie sur la toile ; renvoie le masque (fenêtre = boîte de la forme). */
    fun peindre(t: Toile, forme: Shape, c: FloatArray, couverture: BooleanArray? = null) {
        val b = forme.bounds2D
        val x0 = max(floor(b.minX).toInt() - 2, 0); val y0 = max(floor(b.minY).toInt() - 2, 0)
        val x1 = min(floor(b.maxX).toInt() + 3, t.l); val y1 = min(floor(b.maxY).toInt() + 3, t.h)
        if (x1 <= x0 || y1 <= y0) return
        val m = masque(forme, x0, y0, x1 - x0, y1 - y0)
        for (y in y0 until y1) for (x in x0 until x1) if (m[(y - y0) * (x1 - x0) + x - x0]) {
            t.poser(y * t.l + x, c); couverture?.set(y * t.l + x, true)
        }
    }

    // ------------------------------------------------------------------ rééchantillonnage (Pillow)
    fun interface Filtre { fun k(x: Double): Double }
    val BICUBIQUE = Filtre { x0 -> val a = -0.5; val x = abs(x0)
        if (x < 1) ((a + 2) * x - (a + 3)) * x * x + 1 else if (x < 2) (((x - 5) * x + 8) * x - 4) * a else 0.0 }
    val LANCZOS = Filtre { x -> if (abs(x) >= 3) 0.0 else sinc(x) * sinc(x / 3) }
    private fun sinc(x: Double) = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
    private fun support(f: Filtre) = if (f === LANCZOS) 3.0 else 2.0

    private class Coef(val debut: IntArray, val n: IntArray, val w: Array<DoubleArray>)
    /** Coefficients de Pillow (precompute_coeffs) pour passer de `entree` à `sortie` pixels. */
    private fun coefs(entree: Int, sortie: Int, f: Filtre): Coef {
        val echelle = entree.toDouble() / sortie; val fe = max(echelle, 1.0); val sup = support(f) * fe; val ss = 1.0 / fe
        val debut = IntArray(sortie); val n = IntArray(sortie); val w = arrayOfNulls<DoubleArray>(sortie)
        for (xx in 0 until sortie) {
            val centre = (xx + 0.5) * echelle
            val xmin = max((centre - sup + 0.5).toInt(), 0); val xmax = min((centre + sup + 0.5).toInt(), entree) - xmin
            val ww = DoubleArray(xmax) { f.k((it + xmin - centre + 0.5) * ss) }; val tot = ww.sum()
            if (tot != 0.0) for (i in ww.indices) ww[i] /= tot
            debut[xx] = xmin; n[xx] = xmax; w[xx] = ww
        }
        @Suppress("UNCHECKED_CAST") return Coef(debut, n, w as Array<DoubleArray>)
    }

    /**
     * Rééchantillonne une image à `c` canaux (valeurs 0..255), horizontalement puis verticalement, en arrondissant sur
     * 8 bits après chaque passe comme Pillow. L'image source peut n'être qu'une fenêtre (sx0, sy0, sl, sh) d'une image
     * virtuelle de taille (L, H), nulle ailleurs ; seule la fenêtre de sortie (ox0, oy0, ol, oh) est calculée.
     */
    fun reechantillonner(src: FloatArray, c: Int, sx0: Int, sy0: Int, sl: Int, sh: Int, L: Int, H: Int, lo: Int, ho: Int, f: Filtre,
                         ox0: Int = 0, oy0: Int = 0, ol: Int = lo, oh: Int = ho): FloatArray {
        val cx = coefs(L, lo, f); val cy = coefs(H, ho, f)
        // passe horizontale : lignes de la fenêtre source, colonnes de sortie ox0 until ox0 + ol
        val tmp = FloatArray(sh * ol * c)
        for (y in 0 until sh) for (xo in 0 until ol) {
            val xx = ox0 + xo; val d = cx.debut[xx]; val w = cx.w[xx]
            for (k in 0 until c) {
                var acc = 0.0
                for (i in 0 until cx.n[xx]) { val xs = d + i - sx0; if (xs in 0 until sl) acc += w[i] * src[(y * sl + xs) * c + k] }
                tmp[(y * ol + xo) * c + k] = acc.roundToInt().coerceIn(0, 255).toFloat()
            }
        }
        val out = FloatArray(oh * ol * c)
        for (yo in 0 until oh) {
            val yy = oy0 + yo; val d = cy.debut[yy]; val w = cy.w[yy]
            for (xo in 0 until ol) for (k in 0 until c) {
                var acc = 0.0
                for (i in 0 until cy.n[yy]) { val ys = d + i - sy0; if (ys in 0 until sh) acc += w[i] * tmp[(ys * ol + xo) * c + k] }
                out[(yo * ol + xo) * c + k] = acc.roundToInt().coerceIn(0, 255).toFloat()
            }
        }
        return out
    }

    /** Toile → RVB 0..255, rééchantillonnée en (lo, ho) avec Lanczos. */
    fun reduire(t: Toile, lo: Int, ho: Int): Toile {
        val src = FloatArray(t.p.size) { (t.p[it] * 255f).roundToInt().toFloat() }
        val r = reechantillonner(src, 3, 0, 0, t.l, t.h, t.l, t.h, lo, ho, LANCZOS)
        return Toile(lo, ho).also { for (k in r.indices) it.p[k] = r[k] / 255f }
    }

    // ------------------------------------------------------------------ flous
    /** ImageFilter.GaussianBlur(rayon) de Pillow : trois passes de flou en boîte à rayon fractionnaire, sur 8 bits. */
    fun flouPillow(v: FloatArray, l: Int, h: Int, rayon: Double): FloatArray {
        val passes = 3; val s2 = rayon * rayon / passes; val L = sqrt(s2 * 12 + 1); val lr = floor((L - 1) / 2)
        var a = (2 * lr + 1) * (lr * (lr + 1) - 3 * s2); a /= 6 * (s2 - (lr + 1) * (lr + 1)); val r = lr + a
        var cur = v.copyOf()
        repeat(passes) { cur = boite(cur, l, h, r, horizontal = true) }
        repeat(passes) { cur = boite(cur, l, h, r, horizontal = false) }
        return cur
    }
    private fun boite(v: FloatArray, l: Int, h: Int, fr: Double, horizontal: Boolean): FloatArray {
        val r = fr.toInt(); val ww = 1.0 / (fr * 2 + 1); val fw = (1.0 - (r * 2 + 1) * ww) / 2
        val out = FloatArray(v.size); val n = if (horizontal) l else h; val lignes = if (horizontal) h else l
        for (j in 0 until lignes) {
            fun px(i: Int): Double { val ii = i.coerceIn(0, n - 1); return v[if (horizontal) j * l + ii else ii * l + j].toDouble() }
            var acc = 0.0; for (i in -r..r) acc += px(i)
            for (i in 0 until n) {
                val res = acc * ww + (px(i - r - 1) + px(i + r + 1)) * fw
                out[if (horizontal) j * l + i else i * l + j] = res.roundToInt().coerceIn(0, 255).toFloat()
                acc += px(i + r + 1) - px(i - r)
            }
        }
        return out
    }

    /** scipy.ndimage.gaussian_filter (σ en pixels, noyau tronqué à 4σ, bords en miroir « reflect »). */
    fun flouGaussien(v: FloatArray, l: Int, h: Int, sigma: Double): FloatArray {
        val r = (4.0 * sigma + 0.5).toInt(); val k = DoubleArray(2 * r + 1) { exp(-0.5 * ((it - r) * (it - r)) / (sigma * sigma)) }
        val tot = k.sum(); for (i in k.indices) k[i] /= tot
        fun refl(i: Int, n: Int): Int { var x = i; while (x < 0 || x >= n) x = if (x < 0) -x - 1 else 2 * n - x - 1; return x }
        val tmp = FloatArray(v.size); val out = FloatArray(v.size)
        for (y in 0 until h) for (x in 0 until l) { var a = 0.0; for (i in -r..r) a += k[i + r] * v[y * l + refl(x + i, l)]; tmp[y * l + x] = a.toFloat() }
        for (y in 0 until h) for (x in 0 until l) { var a = 0.0; for (i in -r..r) a += k[i + r] * tmp[refl(y + i, h) * l + x]; out[y * l + x] = a.toFloat() }
        return out
    }

    // ------------------------------------------------------------------ distance
    /** scipy.ndimage.distance_transform_edt : pour chaque pixel vrai, distance (en pixels) au plus proche pixel faux. */
    fun distance(m: BooleanArray, l: Int, h: Int): FloatArray {
        val INF = 1e20; val f = DoubleArray(l * h) { if (m[it]) INF else 0.0 }
        val n = max(l, h); val d = DoubleArray(n); val z = DoubleArray(n + 1); val vv = IntArray(n); val ligne = DoubleArray(n)
        fun dt1(len: Int) {   // Felzenszwalb et Huttenlocher, distance au carré en une dimension
            var k = 0; vv[0] = 0; z[0] = -INF; z[1] = INF
            for (q in 1 until len) {
                var s: Double
                while (true) { val p = vv[k]; s = ((ligne[q] + q * q) - (ligne[p] + p * p)) / (2.0 * q - 2.0 * p); if (s <= z[k]) k-- else break }
                k++; vv[k] = q; z[k] = s; z[k + 1] = INF
            }
            k = 0
            for (q in 0 until len) { while (z[k + 1] < q) k++; val p = vv[k]; d[q] = (q - p).toDouble() * (q - p) + ligne[p] }
        }
        for (x in 0 until l) { for (y in 0 until h) ligne[y] = f[y * l + x]; dt1(h); for (y in 0 until h) f[y * l + x] = d[y] }
        for (y in 0 until h) { for (x in 0 until l) ligne[x] = f[y * l + x]; dt1(l); for (x in 0 until l) f[y * l + x] = d[x] }
        return FloatArray(l * h) { if (m[it]) sqrt(f[it]).toFloat() else 0f }
    }

    // ------------------------------------------------------------------ écriture
    /** Écrit la toile en PNG sRGB avec une résolution déclarée (ppp), pour imprimer à 100 %. */
    fun ecrirePng(t: Toile, fichier: File, ppp: Int = 300) {
        val im = BufferedImage(t.l, t.h, BufferedImage.TYPE_INT_RGB)
        for (i in 0 until t.l * t.h) {
            val r = (t.p[3 * i] * 255f).roundToInt().coerceIn(0, 255); val g = (t.p[3 * i + 1] * 255f).roundToInt().coerceIn(0, 255)
            val b = (t.p[3 * i + 2] * 255f).roundToInt().coerceIn(0, 255)
            im.setRGB(i % t.l, i / t.l, (r shl 16) or (g shl 8) or b)
        }
        fichier.parentFile?.mkdirs()
        val w = ImageIO.getImageWritersByFormatName("png").next(); val param = w.defaultWriteParam
        val meta = w.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(im), param)
        val ppm = (ppp / 0.0254).roundToInt().toString()      // pixels par mètre (300 ppp → 11811)
        val phys = IIOMetadataNode("pHYs").also { it.setAttribute("pixelsPerUnitXAxis", ppm); it.setAttribute("pixelsPerUnitYAxis", ppm); it.setAttribute("unitSpecifier", "meter") }
        meta.mergeTree("javax_imageio_png_1.0", IIOMetadataNode("javax_imageio_png_1.0").also { it.appendChild(phys) })
        ImageIO.createImageOutputStream(fichier.also { if (it.exists()) it.delete() }).use { out ->
            w.output = out; w.write(null, IIOImage(im, null, meta), param); w.dispose()
        }
    }
}
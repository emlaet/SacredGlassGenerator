/*
 * MugDecorsOutils.kt — outils communs aux décors « pierre » du mug colombe (rassemblés le 31 décembre 2026).
 *
 * - grainPixelMug, peindreMug : peinture d'un fond pixel par pixel, avec un grain très léger ;
 * - PistePierre : base d'un décor (fond calculé, puis médaillons, filet ocre et anneau de la colombe) ;
 * - DisqueMedaillon : traitement des deux médaillons (UNI, utilisé par les décors retenus ; EMAIL et SERTI, essais).
 * Ces outils viennent des fichiers d'exploration (MugPiste08PierresEssais.kt, MugPiste08MalachitePolie.kt), archivés.
 */

/** Grain par pixel (±a), par hachage entier. */
fun grainPixelMug(i: Int, j: Int, a: Double): Double {
    var h = (i * 73856093) xor (j * 19349663); h = h xor (h ushr 13); h *= 0x5bd1e995; h = h xor (h ushr 15)
    return ((h and 0xFFFF) / 65535.0 - 0.5) * 2 * a
}

/** Peint la toile : f(x, y, w) donne la couleur au point (px du repère), w = taille d'un pixel de rendu. */
fun peindreMug(t: ToileMug, grain: Double, f: (Double, Double, Double) -> Rgb) {
    val S = RepereMug.S.toDouble()
    ToileMug.parLignes { j ->
        val y = j / S
        for (i in 0 until RepereMug.WS) {
            val c = f(i / S, y, 1 / S); val g = grainPixelMug(i, j, grain)
            t.set(j * RepereMug.WS + i, Rgb(c.r + g, c.g + g, c.b + g))
        }
    }
}

/** Base commune des esquisses : médaillons, filet, anneau de la colombe. */
abstract class PistePierre(nom: String, fichier: String, contour: String, val medaillon: String, val disque: DisqueMedaillon) :
    PisteMug(nom + disque.suffixeNom, fichier + disque.suffixeFichier, contour, 6.0) {
    abstract fun pierre(t: ToileMug)
    open fun dessus(k: DessinMug) {}
    final override fun fond(t: ToileMug) { pierre(t); disque.fond(t, medaillon) }
    final override fun formes(k: DessinMug) {
        dessus(k)
        disque.formes(k, RepereMug.OC, medaillon)
        k.ring(RepereMug.F, 242.0, RepereMug.OC, 1.8)
    }
}

/**
 * Traitement des deux médaillons (rayon 370, filet ocre de 3 px). Ajouté le 30 décembre 2026, idée de Claude :
 * UNI (disque plein, comme avant), EMAIL (la pierre se devine sous un émail sombre, à 15 %), SERTI (disque plein et
 * double filet ocre, comme une monture). Partagé par la malachite polie et le lapis-lazuli.
 */
enum class DisqueMedaillon(val suffixeNom: String, val suffixeFichier: String) {
    UNI("", ""),
    EMAIL(" · émail", "_email"),
    SERTI(" · serti", "_serti");

    /** Assombrit la pierre dans les disques (EMAIL seulement) ; le bord est adouci sur 1 px. */
    fun fond(t: ToileMug, medaillon: String) {
        if (this != EMAIL) return
        val m = Rgb.hex(medaillon); val S = RepereMug.S.toDouble()
        ToileMug.parLignes { j ->
            val y = j / S
            for (i in 0 until RepereMug.WS) {
                val x = i / S
                val d = minOf(kotlin.math.hypot(x - RepereMug.F[0], y - RepereMug.F[1]), kotlin.math.hypot(x - RepereMug.B[0], y - RepereMug.B[1]))
                if (d > 372) continue
                val k = j * RepereMug.WS + i
                val c = Rgb(t.r[k].toDouble(), t.g[k].toDouble(), t.b[k].toDouble())
                t.set(k, Rgb.mix(c, m, 0.85))
            }
        }
    }

    fun formes(k: DessinMug, filet: String, medaillon: String) {
        for (o in listOf(RepereMug.F, RepereMug.B)) when (this) {
            UNI -> { k.disc(o, 373.0, filet); k.disc(o, 370.0, medaillon) }
            EMAIL -> k.ring(o, 371.5, filet, 3.0)
            SERTI -> { k.disc(o, 373.0, filet); k.disc(o, 370.0, medaillon); k.ring(o, 362.0, filet, 1.2) }
        }
    }
}

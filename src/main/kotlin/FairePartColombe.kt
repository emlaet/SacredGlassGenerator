/*
 * FairePartColombe.kt — programme qui génère les faire-parts de communion à la colombe.
 *
 * Lancement dans IntelliJ : flèche verte dans la marge, à côté de `object FairePartColombe` (ou de `fun main`).
 * Sans argument, il génère les trois finalistes dans exports/faire-part-colombe/ (à la racine du projet) :
 *   <code>_impression_149mm_fond_perdu_300ppp.png  fichier pour Gelato (fond perdu de 4 mm compris, 1760 × 1760 px)
 *   <code>_apercu_141mm_300ppp.png                  carte au format fini, sans fond perdu (angles droits :
 *                                                   Gelato arrondit les angles à la découpe)
 *   finalistes_planche.png                          les trois aperçus côte à côte, numérotés, à envoyer par message
 * Arguments facultatifs (Run > Edit Configurations > Program arguments) :
 *   1er : dossier de sortie ; suivants : codes des recettes (H11-A1, F1-A, B2, H11-A, L5-C1) ou « toutes »,
 *   ou « comparer » : les finalistes dans les matières de verre (planche comparaison_verres.png et détail),
 *   ou « finitions » [codes…] : H11-A1 et F1-A dans les finitions de FairePartFinitions.kt (toutes par défaut).
 * Matière du verre : constante VERRE ci-dessous (DOUX = rendu validé ; INTERMEDIAIRE ; ROSACES ; ADAPTE).
 * Durée : de l'ordre d'une minute par carte (rendu sur le processeur, sans fenêtre OpenRNDR).
 */

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.roundToInt

object FairePartColombe {
    // <-- swap ici : matière du verre des exports
    //   FairePartRendu.Verre.DOUX           — rendu validé des palettes (presque plat)
    //   FairePartRendu.Verre.INTERMEDIAIRE  — verre des rosaces adouci (« softGlass »)
    //   FairePartRendu.Verre.ROSACES        — verre des rosaces
    //   FairePartRendu.Verre.ADAPTE         — ingrédients des rosaces, à l'échelle de la carte
    val VERRE = FairePartRendu.Verre.DOUX
    // <-- swap ici : finition des exports (FairePartFinitions.kt) ; null = rendu validé avec la matière VERRE ci-dessus.
    //   "G4" — fusion propre à chaque architecture ; "R" — G4 sur verre satiné ; "M1", "M3", "G1"… — essais
    val FINITION: String? = null

    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = File(args.getOrNull(0) ?: "exports/faire-part-colombe")
        val demandes = args.drop(1)
        if (demandes == listOf("comparer")) { comparer(dossier); return }
        if (demandes.firstOrNull() == "finitions") {        // essais de finition : aperçus de H11-A1 et F1-A pour chaque finition
            val codes = demandes.drop(1).ifEmpty { FairePartFinitions.CODES }
            for (rec in listOf("H11-A1", "F1-A").map { FairePartRecettes.recette(it) }) for (code in codes) {
                val fin = FairePartFinitions.finition(code, rec.architecture); val carte = FairePartRendu.rendre(rec, fin)
                FairePartOutils.ecrirePng(carte.apercu, File(dossier, "${rec.code}_${fin.code}_apercu_141mm_300ppp.png"))
                println("${rec.code} · ${fin.code} (${fin.titre}) : fait")
            }
            return
        }
        val recettes = when {
            demandes.isEmpty() -> FairePartRecettes.TOUTES.filter { it.finaliste }
            demandes == listOf("toutes") -> FairePartRecettes.TOUTES
            else -> demandes.map { FairePartRecettes.recette(it) }
        }
        val apercus = mutableListOf<Pair<String, FairePartOutils.Toile>>()
        for (rec in recettes) {
            val debut = System.currentTimeMillis()
            val carte = FINITION?.let { FairePartRendu.rendre(rec, FairePartFinitions.finition(it, rec.architecture)) } ?: FairePartRendu.rendre(rec, VERRE)
            FairePartOutils.ecrirePng(carte.impression, File(dossier, "${rec.code}_impression_149mm_fond_perdu_300ppp.png"))
            FairePartOutils.ecrirePng(carte.apercu, File(dossier, "${rec.code}_apercu_141mm_300ppp.png"))
            apercus += rec.code to carte.apercu
            println("${rec.titre} : terminé en ${(System.currentTimeMillis() - debut) / 1000} s")
        }
        if (apercus.size > 1) planche(apercus, File(dossier, "finalistes_planche.png"))
        println("Fichiers écrits dans ${dossier.absolutePath}")
    }

    /** Les finalistes dans les trois matières : planche 3 × 3 (lignes : finalistes ; colonnes : verres) et détail. */
    private fun comparer(dossier: File) {
        val fin = FairePartRecettes.TOUTES.filter { it.finaliste }; val verres = FairePartRendu.Verre.values().toList()
        val c = 760; val m = 50; val haut = 90; val gauche = 70
        val im = BufferedImage(gauche + verres.size * (c + m), haut + fin.size * (c + m), BufferedImage.TYPE_INT_RGB)
        val det = 600; val di = BufferedImage(gauche + verres.size * (det + m), haut + fin.size * (det + m), BufferedImage.TYPE_INT_RGB)
        val gs = listOf(im.createGraphics(), di.createGraphics())
        for (g in gs) { g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.color = Color.WHITE; g.fillRect(0, 0, 10000, 10000); g.font = Font(Font.SANS_SERIF, Font.PLAIN, 30); g.color = Color(0x3B, 0x2A, 0x26) }
        val noms = mapOf(FairePartRendu.Verre.DOUX to "Verre actuel (doux)", FairePartRendu.Verre.INTERMEDIAIRE to "Intermédiaire (softGlass)",
            FairePartRendu.Verre.ROSACES to "Verre des rosaces", FairePartRendu.Verre.ADAPTE to "Verre adapté à la carte")
        verres.forEachIndexed { j, v -> gs[0].drawString(noms.getValue(v), gauche + j * (c + m), 55); gs[1].drawString(noms.getValue(v) + " (×2)", gauche + j * (det + m), 55) }
        fin.forEachIndexed { i, rec ->
            gs[0].drawString("${i + 1}", 20, haut + i * (c + m) + c / 2); gs[1].drawString("${i + 1}", 20, haut + i * (det + m) + det / 2)
            verres.forEachIndexed { j, v ->
                val carte = FairePartRendu.rendre(rec, v)
                FairePartOutils.ecrirePng(carte.apercu, File(dossier, "${rec.code}_${v.name.lowercase()}_apercu_141mm_300ppp.png"))
                coller(im, FairePartOutils.reduire(carte.apercu, c, c), gauche + j * (c + m), haut + i * (c + m))
                // détail : 300 × 300 px autour du médaillon (haut gauche du disque), agrandis ×2
                val (x0, y0) = if (rec.architecture == "F1_v3") 430 to 230 else 420 to 300
                val z = FairePartOutils.Toile(det, det)
                for (y in 0 until det) for (x in 0 until det) { val sI = (y0 + y / 2) * carte.apercu.l + x0 + x / 2
                    for (k in 0..2) z.p[3 * (y * det + x) + k] = carte.apercu.p[3 * sI + k] }
                coller(di, z, gauche + j * (det + m), haut + i * (det + m))
                println("${rec.code} · ${v.name} : fait")
            }
        }
        gs.forEach { it.dispose() }; dossier.mkdirs()
        ImageIO.write(im, "png", File(dossier, "comparaison_verres.png")); ImageIO.write(di, "png", File(dossier, "comparaison_verres_detail.png"))
        println("Fichiers écrits dans ${dossier.absolutePath}")
    }

    private fun coller(im: BufferedImage, t: FairePartOutils.Toile, x0: Int, y0: Int) {
        for (y in 0 until t.h) for (x in 0 until t.l) { val i = y * t.l + x
            im.setRGB(x0 + x, y0 + y, ((t.p[3 * i] * 255).roundToInt() shl 16) or ((t.p[3 * i + 1] * 255).roundToInt() shl 8) or (t.p[3 * i + 2] * 255).roundToInt()) }
    }

    /** Aperçus côte à côte (900 px chacun), numérotés 1, 2, 3… sans les codes de travail. */
    private fun planche(apercus: List<Pair<String, FairePartOutils.Toile>>, fichier: File) {
        val c = 900; val marge = 60; val bas = 90
        val im = BufferedImage(marge + apercus.size * (c + marge), marge + c + bas, BufferedImage.TYPE_INT_RGB)
        val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color.WHITE; g.fillRect(0, 0, im.width, im.height)
        g.font = Font(Font.SERIF, Font.PLAIN, 44); g.color = Color(0x5A, 0x4A, 0x4A)
        apercus.forEachIndexed { n, (_, t) ->
            val r = FairePartOutils.reduire(t, c, c); val x0 = marge + n * (c + marge)
            for (y in 0 until c) for (x in 0 until c) {
                val i = y * c + x
                im.setRGB(x0 + x, marge + y, ((r.p[3 * i] * 255).roundToInt() shl 16) or ((r.p[3 * i + 1] * 255).roundToInt() shl 8) or (r.p[3 * i + 2] * 255).roundToInt())
            }
            val txt = "${n + 1}"; g.drawString(txt, x0 + (c - g.fontMetrics.stringWidth(txt)) / 2, marge + c + 62)
        }
        g.dispose(); fichier.parentFile?.mkdirs(); ImageIO.write(im, "png", fichier)
    }
}
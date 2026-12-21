/*
 * FairePartFinitions.kt — essais de finition et de matière du faire-part à la colombe (briefs du 17 décembre 2026).
 *
 * Deux séries, appliquées à H11-A1 et à F1-A sans rien changer à l'architecture, aux couleurs, aux plombs dessinés
 * ni à la colombe (sauf, pour G3 et G4, l'épaisseur relative de ses traits) :
 *   MATIERES  : recherche d'un verre (actuel, adapté, M1 opalescent délicat, M2 soufflé contemporain, M3 satiné lumineux).
 *   GRAPHIQUE : sophistication du rendu doux par le dessin (G0 référence, G1 relief subtil, G2 architecture et
 *               hiérarchie des plombs, G3 finition éditoriale, G4 fusion).
 * Pour tout générer d'un coup : flèche verte à côté de `object FairePartEssais` (en bas de ce fichier), sans argument.
 * Les fichiers vont dans exports/faire-part-colombe/essais/ : <design>_<code>_apercu_141mm_300ppp.png (format fini,
 * sans fond perdu), pour H11-A1 et F1-A et les codes
 * (M0, MA, M1, M2, M3, G0, G1, G2, G3, G4, R… voir CODES).
 * Toutes les valeurs sont des fractions de clarté (0,03 = 3 %) ou des distances en u (1 u = 0,226 mm).
 */

import FairePartRendu.Finition
import FairePartRendu.Verre

object FairePartFinitions {

    val MATIERES = listOf(
        Finition("M0", "Verre actuel (doux)"),
        Finition("MA", "Verre adapté à la carte", verre = Verre.ADAPTE),
        Finition("M1", "Verre opalescent délicat", bord = 0.035, largeurBord = 4.0, opale = 0.022, nuance = 0.012, satin = 0.015,
            densiteAccent = 1.4, nacre = true),
        Finition("M2", "Verre soufflé contemporain", bord = 0.035, largeurBord = 4.0, ondes = 0.010, longueurOnde = 10.0, opale = 0.008,
            densiteAccent = 1.3, nacre = true),
        Finition("M3", "Verre satiné lumineux", bord = 0.025, largeurBord = 3.0, satin = 0.03, opale = 0.006, reflet = 0.07,
            densiteAccent = 1.2, nacre = true),
    )

    val GRAPHIQUE = listOf(
        Finition("G0", "Référence"),
        Finition("G1", "Relief subtil", relief = 0.035, largeurRelief = 2.5, lisere = 0.03, profondeur = 0.025),
        Finition("G2", "Architecture et hiérarchie des plombs",
            epaisseurs = mapOf("principal" to 1.5, "secondaire" to 0.8, "contour" to 1.2), jonctions = true, doubleLigne = true),
        Finition("G3", "Finition éditoriale", tonal = 0.025, alternance = 0.012, nacre = true,
            epaisseurs = mapOf("principal" to 1.1, "secondaire" to 0.8, "contour" to 1.0), jonctions = true, traitsColombe = true),
    )

    /** G4 — fusion, propre à chaque architecture : H11-A1 gagne par sa construction (plombs hiérarchisés, jonctions,
     *  relief discret) ; F1-A par la finesse de ses contours et la qualité de ses surfaces (traits fins, profondeur). */
    val FUSION = mapOf(
        "H11A3_A1" to Finition("G4", "Fusion (H11-A1)", relief = 0.025, largeurRelief = 2.5, lisere = 0.015, nacre = true,
            epaisseurs = mapOf("principal" to 1.4, "secondaire" to 0.8, "contour" to 1.2), jonctions = true, traitsColombe = true),
        "F1_v3" to Finition("G4", "Fusion (F1-A)", relief = 0.03, largeurRelief = 2.5, profondeur = 0.02, tonal = 0.02, nacre = true,
            epaisseurs = mapOf("principal" to 1.2, "secondaire" to 0.8, "contour" to 1.1), jonctions = true, traitsColombe = true),
    )

    /** R — proposition de synthèse des deux séries : la fusion G4 de l'architecture, sur le verre satiné M3. */
    fun synthese(architecture: String): Finition = FUSION.getValue(architecture).copy(code = "R", titre = "Synthèse : G4 + verre satiné",
        bord = 0.025, largeurBord = 3.0, satin = 0.03, opale = 0.006, reflet = 0.07, densiteAccent = 1.2)

    /** Finition par code ; G4 et R dépendent de l'architecture. */
    fun finition(code: String, architecture: String): Finition = when (code) {
        "G4" -> FUSION.getValue(architecture)
        "R" -> synthese(architecture)
        else -> (MATIERES + GRAPHIQUE).firstOrNull { it.code == code } ?: error("Finition inconnue : $code")
    }

    val CODES = MATIERES.map { it.code } + GRAPHIQUE.map { it.code } + listOf("G4", "R")
}

/** Programme des essais : toutes les finitions, pour H11-A1 et F1-A, sans argument à régler. */
object FairePartEssais {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = java.io.File(args.getOrNull(0) ?: "exports/faire-part-colombe/essais")
        val codes = args.drop(1).ifEmpty { FairePartFinitions.CODES }
        println("Essais de finition : ${codes.size} versions × 2 designs, dans ${dossier.absolutePath}")
        for (rec in listOf("H11-A1", "F1-A").map { FairePartRecettes.recette(it) }) for (code in codes) {
            val debut = System.currentTimeMillis()
            val fin = FairePartFinitions.finition(code, rec.architecture)
            val apercu = java.io.File(dossier, "${rec.code}_${fin.code}_apercu_141mm_300ppp.png")
            FairePartOutils.ecrirePng(FairePartRendu.apercu(rec, fin), apercu)
            println("  ${apercu.name} — ${fin.titre} (${(System.currentTimeMillis() - debut) / 1000} s)")
        }
        println("Terminé.")
    }
}
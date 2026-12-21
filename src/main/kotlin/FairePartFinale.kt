/*
 * FairePartFinale.kt — brief « Étape finale : ajustements de finition des deux finalistes » (17 décembre 2026, soir).
 *
 * Références : F1-A S1 (A2 sans perles + colombe de B2) et H11-A1 S2 (C2 marquée sans perles + colombe de B2),
 * définies dans FairePartEtape2.SYNTHESES. Chaque ajustement part de la référence et ne modifie que les paramètres
 * indiqués ; architecture, palettes, colombe et tracé des plombs inchangés. Valeurs en points de clarté OKLab
 * (0,05 = 5 points), saturation en facteur (1,05 = +5 %), distances en u (1 u = 0,226 mm).
 *
 * Lancement : flèche verte à côté de `object FairePartFinaleProgramme` (en bas). Aperçus 141 mm dans
 * exports/faire-part-colombe/finale/.
 */

import FairePartRendu.Finition

object FairePartFinale {
    data class Ajustement(val finition: Finition, val modifications: String)

    private fun ref(architecture: String, code: String) = FairePartEtape2.SYNTHESES.getValue(architecture).first { it.finition.code == code }.finition

    /** H11-A1 : conserver le caractère joaillier, atténuer le relief de la bande et le contraste du médaillon. */
    val H11: List<Ajustement> = run {
        val r = ref("H11A3_A1", "S2").copy(code = "Réf", titre = "Référence S2")
        val h1 = r.copy(code = "H1", titre = "Relief adouci", degradeAnneaux = r.degradeAnneaux * 0.8, alternance = r.alternance * 0.8,
            chromaAccents = 1 + (r.chromaAccents - 1) * 0.8)
        val h2 = r.copy(code = "H2", titre = "Médaillon nacré adouci", forceNacre = 0.65)
        val h3 = r.copy(code = "H3", titre = "Accents framboise équilibrés", chromaAccents = 1.0, clarteAccents = 0.012,
            epaisseurs = mapOf("principal" to 1.2, "secondaire" to 0.75, "contour" to 1.0))
        val hs = r.copy(code = "HS", titre = "Synthèse", degradeAnneaux = r.degradeAnneaux * 0.8, alternance = r.alternance * 0.8,
            chromaAccents = 1.03, clarteAccents = 0.006, forceNacre = 0.7, epaisseurs = mapOf("principal" to 1.2, "secondaire" to 0.75, "contour" to 1.0))
        listOf(
            Ajustement(r, "C2 marquée sans perles + colombe de B2 : dégradé des anneaux 0,08 ; alternance entre voisines 3,2 % ; saturation des anneaux ×1,08 ; médaillon nacré (contraste 1) ; plombs d'une teinte 1,3 / 0,75 / 1,1 u."),
            Ajustement(h1, "Relief de la bande −20 % : dégradé des anneaux 0,08 → 0,064 ; alternance 3,2 → 2,6 % ; saturation des anneaux ×1,08 → ×1,064."),
            Ajustement(h2, "Contraste du médaillon nacré 1 → 0,65 : centre moins éclatant, ombre périphérique 35 % plus légère."),
            Ajustement(h3, "Saturation des anneaux ×1,08 → ×1 (couleurs de la palette) et +1,2 point de clarté ; plombs principaux 1,3 → 1,2 u, contour du médaillon 1,1 → 1,0 u."),
            Ajustement(hs, "H1 (relief −20 %) + H2 (médaillon, contraste 0,7) + H3 modéré (saturation ×1,03, +0,6 point ; plombs 1,2 / 0,75 / 1,0 u)."),
        )
    }

    /** F1-A : préserver la légèreté ; enrichir la base, affiner l'archivolte, harmoniser médaillon, archivolte et base. */
    val F1: List<Ajustement> = run {
        val r = ref("F1_v3", "S1").copy(code = "Réf", titre = "Référence S1")
        val f1 = r.copy(code = "F1", titre = "Base enrichie", degradeVertical = mapOf(0 to 0.035))
        val f2 = r.copy(code = "F2", titre = "Archivolte affinée", veloursAccents = 0.03, largeurVeloursAccents = 4.0, chromaAccents = 1.03,
            clarteAccents = -0.005)
        val f3 = r.copy(code = "F3", titre = "Harmonisation générale", forceNacre = 0.8, degradeVertical = mapOf(0 to 0.025),
            veloursAccents = 0.02, lumierePeripherie = -0.025)
        val fs = r.copy(code = "FS", titre = "Synthèse", degradeVertical = mapOf(0 to 0.035), veloursAccents = 0.025, largeurVeloursAccents = 4.0,
            chromaAccents = 1.03, clarteAccents = -0.008, forceNacre = 0.85, lumierePeripherie = -0.03)
        listOf(
            Ajustement(r, "A2 sans perles + colombe de B2 : dégradés 0,022 ; anneaux 0,045 ; lumière centrée +0,015 / −0,035 ; médaillon nacré cerclé d'un filet ; double filet autour du médaillon ; saturation des anneaux ×1,06, −1,5 point."),
            Ajustement(f1, "Pièce basse : dégradé vertical de ±3,5 points (haut plus clair, bas plus profond), qui prolonge la lumière du médaillon vers le bas ; aucun contour ajouté."),
            Ajustement(f2, "Archivolte, clé et base : bords 3 points plus profonds sur ≈ 1 mm (finition), saturation ×1,06 → ×1,03 (framboise moins intense), −1,5 → −0,5 point."),
            Ajustement(f3, "Même lumière pour le médaillon (contraste 0,8), l'archivolte et la base (bords +2 points), et la pièce basse (dégradé ±2,5 points) ; périphérie −3,5 → −2,5 points."),
            Ajustement(fs, "F1 (pièce basse ±3,5 points) + F2 modéré (bords des anneaux 2,5 points, saturation ×1,03, −0,8 point) + médaillon contraste 0,85 ; périphérie −3 points."),
        )
    }

    fun ajustements(architecture: String) = if (architecture == "F1_v3") F1 else H11
}

/** Programme de l'étape finale : aperçus 141 mm des cinq versions de chaque architecture. */
object FairePartFinaleProgramme {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = java.io.File(args.getOrNull(0) ?: "exports/faire-part-colombe/finale")
        println("Étape finale : aperçus dans ${dossier.absolutePath}")
        for (rec in listOf("H11-A1", "F1-A").map { FairePartRecettes.recette(it) })
            for (a in FairePartFinale.ajustements(rec.architecture)) {
                val code = if (a.finition.code == "Réf") "REF" else a.finition.code
                val f = java.io.File(dossier, "${rec.code}_${code}_apercu_141mm_300ppp.png")
                FairePartOutils.ecrirePng(FairePartRendu.apercu(rec, a.finition), f); println("  ${f.name} — ${a.finition.titre}")
            }
        println("Terminé.")
    }
}
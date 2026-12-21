/*
 * FairePartEtape2.kt — brief « Exploration artistique, étape 2 : sophistication et signature graphique » (17 déc. 2026).
 *
 * Sept propositions par architecture (A1 à A3, B1, B2, C1, C2) et la référence E0, réglées séparément pour F1-A
 * (ogive) et H11-A1 (cercle). Aucun effet de verre ni de dorure ; tracé, couleurs de référence et colombe inchangés.
 * Les effets agissent sur la clarté OKLab à saturation conservée (valeurs en points de clarté : 0,03 = 3 points) ;
 * distances en u (1 u = 0,226 mm).
 *
 * Lancement : flèche verte à côté de `object FairePartEtape2Programme` (en bas). Aperçus 141 mm dans
 * exports/faire-part-colombe/etape2/. Avec les arguments « exports/faire-part-colombe/syntheses syntheses » :
 * les synthèses (S1, S2, S3) et la référence.
 */

import FairePartRendu.Finition

object FairePartEtape2 {
    data class Proposition(val finition: Finition, val description: String)

    private val PLOMBS_HIER = mapOf("principal" to 1.25, "secondaire" to 0.8, "contour" to 1.1)

    /** Base A1 commune (dégradés très doux, lumière centrée, médaillon nacré, filets, plombs d'une teinte hiérarchisés). */
    private fun a1(degAnneaux: Double) = Finition("A1", "Éditorial équilibré", degradeDirectionnel = 0.022, degradeAnneaux = degAnneaux,
        lumiereCentre = 0.015, lumierePeripherie = -0.035, chroma = 1.03, nacre = true, filet = 0.05, distanceFilet = 2.4, filetMedaillonSeul = true,
        plombsUnis = true, epaisseurs = PLOMBS_HIER, jonctions = true, traitsColombe = true)

    /** F1-A (ogive) : archivolte, transition avec les pièces latérales, base et raccords, dialogue médaillon–colombe–ogive. */
    val F1 = run {
        val a1 = a1(0.045)
        listOf(
            Proposition(Finition("E0", "Référence"), "Rendu actuel, sans modification."),
            Proposition(a1, "Dégradés très doux dans les grandes pièces (2,2 points vers la lumière) ; archivolte claire au bord intérieur, plus dense à l'extérieur ; lumière centrée sur le médaillon, périphérie à −3,5 points ; médaillon nacré ; filet ton sur ton dans le médaillon seulement ; plombs d'une seule teinte, 1,25 / 0,8 / 1,1 u ; colombe hiérarchisée."),
            Proposition(a1.copy(code = "A2", titre = "Éditorial joaillier", filetsAutour = listOf(2.2, 3.6), forceFiletsAutour = 0.06,
                couleurPerles = "#B15180", taillePerles = 2.6, perles = true, chromaAccents = 1.06, clarteAccents = -0.015),
                "A1, plus : double filet ton sur ton autour du médaillon (à 0,5 et 0,8 mm) ; perles framboise aux joints de la clé et de la base ; archivolte et base plus présentes (saturation +6 %, −1,5 point)."),
            Proposition(a1.copy(code = "A3", titre = "Éditorial sculptural", gaufrage = 0.05, largeurGaufrage = 2.2, ombres = 0.03, filet = 0.06, filetMedaillonSeul = true),
                "A1, plus : gaufrage imprimé (bord tourné vers la lumière +5 points, bord opposé −5, sur 0,5 mm) ; archivolte et base légèrement en avant des pièces latérales (ombre très fine) ; filet du médaillon un peu plus marqué."),
            Proposition(Finition("B1", "Papier d'art lumineux", papier = 0.008, echellePapier = 0.5, lumiereCentre = 0.02, lumierePeripherie = -0.045,
                degradeDirectionnel = 0.022, degradeAnneaux = 0.035, chroma = 1.04, nacre = true, filet = 0.05, filetMedaillonSeul = true),
                "Grain de papier très fin et régulier (0,11 à 0,35 mm, ±0,8 point) ; lumière centrée plus large ; médaillon nacré et cerclé d'un filet intérieur ; roses un peu plus denses (+4 %)."),
            Proposition(Finition("B2", "Colombe mise en valeur", plumage = 1.45, grisailleColombe = "#DCCBC9", traitsColombe = true, ombreColombe = 0.09,
                flouOmbreColombe = 3.0, lumiereCentre = 0.025, lumierePeripherie = -0.03, degradeDirectionnel = 0.015, nacre = true),
                "Plumage plus modelé (×1,45) dans un gris rosé au lieu du gris neutre ; traits hiérarchisés ; ombre portée légère et diffuse (σ 0,7 mm) qui détache la colombe du médaillon et de la baie ; lumière centrée autour d'elle."),
            Proposition(Finition("C1", "Géométrie précieuse", plombsUnis = true, epaisseurs = mapOf("principal" to 1.3, "secondaire" to 0.75, "contour" to 1.1),
                jonctions = true, filet = 0.06, distanceFilet = 2.4, filetMedaillonSeul = true, filetsAutour = listOf(2.2, 3.6), forceFiletsAutour = 0.06,
                perles = true, couleurPerles = "#B15180", taillePerles = 2.4, traitsColombe = true),
                "Aplats nets, sans dégradé ; plombs d'une teinte en trois épaisseurs (1,3 / 0,75 / 1,1 u) ; filet intérieur ton sur ton dans le médaillon ; double filet autour du médaillon ; perles framboise aux joints."),
            Proposition(Finition("C2", "Architecture raffinée", plombsUnis = true, epaisseurs = mapOf("principal" to 1.3, "secondaire" to 0.75, "contour" to 1.1),
                jonctions = true, filet = 0.06, distanceFilet = 2.4, filetMedaillonSeul = true, filetsAutour = listOf(2.2, 3.6), forceFiletsAutour = 0.05,
                perles = true, couleurPerles = "#B15180", taillePerles = 2.4, traitsColombe = true, alternance = 0.02, degradeAnneaux = 0.05,
                chromaAccents = 1.05, nacre = true),
                "C1, plus : nuances distinctes entre pièces voisines (±2 %) ; archivolte et base dégradées du bord intérieur clair au bord extérieur dense ; médaillon nacré."),
        )
    }

    /** H11-A1 (cercle) : profondeur du cercle, hiérarchie des contours, transitions, rapport médaillon–colombe–couronne. */
    val H11 = run {
        val a1 = a1(0.04)
        listOf(
            Proposition(Finition("E0", "Référence"), "Rendu actuel, sans modification."),
            Proposition(a1, "Dégradés très doux dans les grandes pièces (2,2 points vers la lumière) ; couronne et bande claires au bord intérieur, plus denses à l'extérieur ; lumière centrée sur le médaillon, périphérie à −3,5 points ; médaillon nacré ; filet ton sur ton dans le médaillon seulement ; plombs d'une seule teinte, 1,25 / 0,8 / 1,1 u ; colombe hiérarchisée."),
            Proposition(a1.copy(code = "A2", titre = "Éditorial joaillier",
                couleurPerles = "#B4497A", taillePerles = 2.6, perles = true, chromaAccents = 1.05, clarteAccents = -0.01),
                "A1, plus : perles framboise aux joints de la couronne ; couronne et bande plus présentes (saturation +5 %, −1 point)."),
            Proposition(a1.copy(code = "A3", titre = "Éditorial sculptural", gaufrage = 0.05, largeurGaufrage = 2.2, ombres = 0.03, filet = 0.06, filetMedaillonSeul = true),
                "A1, plus : gaufrage imprimé (bord tourné vers la lumière +5 points, bord opposé −5, sur 0,5 mm) ; couronne en léger avant-plan sur le médaillon et la bande sur le fond (ombre très fine) ; filet du médaillon un peu plus marqué."),
            Proposition(Finition("B1", "Papier d'art lumineux", papier = 0.008, echellePapier = 0.5, lumiereCentre = 0.02, lumierePeripherie = -0.045,
                degradeDirectionnel = 0.022, degradeAnneaux = 0.03, chroma = 1.04, nacre = true, filet = 0.05, filetMedaillonSeul = true),
                "Grain de papier très fin et régulier (0,11 à 0,35 mm, ±0,8 point) ; lumière centrée plus large ; médaillon nacré et cerclé d'un filet intérieur ; roses un peu plus denses (+4 %)."),
            Proposition(Finition("B2", "Colombe mise en valeur", plumage = 1.45, grisailleColombe = "#DCCBC9", traitsColombe = true, ombreColombe = 0.09,
                flouOmbreColombe = 3.0, lumiereCentre = 0.025, lumierePeripherie = -0.03, degradeDirectionnel = 0.015, nacre = true),
                "Plumage plus modelé (×1,45) dans un gris rosé au lieu du gris neutre ; traits hiérarchisés ; ombre portée légère et diffuse (σ 0,7 mm) qui détache la colombe du médaillon ; lumière centrée autour d'elle."),
            Proposition(Finition("C1", "Géométrie précieuse", plombsUnis = true, epaisseurs = mapOf("principal" to 1.3, "secondaire" to 0.75, "contour" to 1.1),
                jonctions = true, filet = 0.06, distanceFilet = 2.4, filetMedaillonSeul = true,
                perles = true, couleurPerles = "#B4497A", taillePerles = 2.4, traitsColombe = true),
                "Aplats nets, sans dégradé ; plombs d'une teinte en trois épaisseurs (1,3 / 0,75 / 1,1 u) ; filet intérieur ton sur ton dans le médaillon ; perles framboise aux joints de la couronne."),
            Proposition(Finition("C2", "Architecture raffinée", plombsUnis = true, epaisseurs = mapOf("principal" to 1.3, "secondaire" to 0.75, "contour" to 1.1),
                jonctions = true, filet = 0.06, distanceFilet = 2.4, filetMedaillonSeul = true,
                perles = true, couleurPerles = "#B4497A", taillePerles = 2.4, traitsColombe = true, alternance = 0.02, degradeAnneaux = 0.05,
                chromaAccents = 1.05, nacre = true),
                "C1, plus : nuances distinctes entre pièces voisines (±2 %) ; couronne et bande dégradées du bord intérieur clair au bord extérieur dense ; médaillon nacré."),
        )
    }

    fun propositions(architecture: String) = if (architecture == "F1_v3") F1 else H11

    // ------------------------------------------------------------------ synthèses (17 déc., 16 h)
    /** Colombe de B2 : plumage modelé dans un gris rosé, traits hiérarchisés, ombre portée légère et diffuse. */
    private fun colombeB2(f: Finition) = f.copy(plumage = 1.45, grisailleColombe = "#DCCBC9", traitsColombe = true, ombreColombe = 0.09, flouOmbreColombe = 3.0)

    /** Version « marquée » : dégradés, lumière et présence des anneaux ×1,6. */
    private fun marquee(f: Finition, code: String) = f.copy(code = code, titre = f.titre + " (marquée)",
        degradeDirectionnel = f.degradeDirectionnel * 1.6, degradeAnneaux = f.degradeAnneaux * 1.6,
        lumiereCentre = f.lumiereCentre * 1.6, lumierePeripherie = f.lumierePeripherie * 1.6,
        chromaAccents = 1 + (f.chromaAccents - 1) * 1.6, clarteAccents = f.clarteAccents * 1.6, alternance = f.alternance * 1.6)

    val SYNTHESES: Map<String, List<Proposition>> = run {
        val f1 = colombeB2(F1.first { it.finition.code == "A2" }.finition.copy(code = "S1", titre = "A2 + colombe B2", perles = false))
        val h1 = colombeB2(H11.first { it.finition.code == "C2" }.finition.copy(code = "S1", titre = "C2 + colombe B2", perles = false))
        val h3 = colombeB2(H11.first { it.finition.code == "A1" }.finition.copy(code = "S3", titre = "A1 + colombe B2"))
        mapOf(
            "F1_v3" to listOf(
                Proposition(f1, "A2 sans perles (dégradés très doux, lumière centrée, médaillon nacré cerclé d'un filet, double filet autour du médaillon dans la baie, archivolte et base plus présentes) + colombe de B2."),
                Proposition(marquee(f1, "S2"), "S1 avec dégradés, lumière et présence de l'archivolte ×1,6.")),
            "H11A3_A1" to listOf(
                Proposition(h1, "C2 sans perles (plombs d'une teinte en trois épaisseurs, nuances entre pièces voisines, couronne et bande dégradées, médaillon nacré cerclé d'un filet) + colombe de B2."),
                Proposition(marquee(h1, "S2"), "S1 avec nuances, dégradés des anneaux et présence de la couronne ×1,6."),
                Proposition(h3, "Solution de repli : A1 (dégradés très doux, lumière centrée, médaillon nacré) + colombe de B2.")))
    }
}

/** Programme de l'étape 2 : aperçus 141 mm des huit versions de chaque architecture (ou des codes passés en arguments). */
object FairePartEtape2Programme {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = java.io.File(args.getOrNull(0) ?: "exports/faire-part-colombe/etape2")
        val codes = args.drop(1)
        if (codes == listOf("syntheses")) {
            println("Synthèses : aperçus dans ${dossier.absolutePath}")
            for (rec in listOf("H11-A1", "F1-A").map { FairePartRecettes.recette(it) })
                for (p in FairePartEtape2.SYNTHESES.getValue(rec.architecture) + FairePartEtape2.propositions(rec.architecture).filter { it.finition.code == "E0" }) {
                    val f = java.io.File(dossier, "${rec.code}_${p.finition.code}_apercu_141mm_300ppp.png")
                    FairePartOutils.ecrirePng(FairePartRendu.apercu(rec, p.finition), f); println("  ${f.name}")
                }
            return
        }
        println("Étape 2 : aperçus dans ${dossier.absolutePath}")
        for (rec in listOf("H11-A1", "F1-A").map { FairePartRecettes.recette(it) })
            for (p in FairePartEtape2.propositions(rec.architecture).filter { codes.isEmpty() || it.finition.code in codes }) {
                val debut = System.currentTimeMillis()
                val f = java.io.File(dossier, "${rec.code}_${p.finition.code}_apercu_141mm_300ppp.png")
                FairePartOutils.ecrirePng(FairePartRendu.apercu(rec, p.finition), f)
                println("  ${f.name} — ${p.finition.titre} (${(System.currentTimeMillis() - debut) / 1000} s)")
            }
        println("Terminé.")
    }
}
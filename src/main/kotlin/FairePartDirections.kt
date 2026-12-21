/*
 * FairePartDirections.kt — brief « Exploration artistique avancée » (17 décembre 2026), étape 1.
 *
 * Dix directions graphiques pour H11-A1 et F1-A, sans aucun effet de verre : couleurs de référence, architecture,
 * colombe et plombs dessinés inchangés. Les effets de lumière et de surface agissent sur la clarté OKLab en gardant
 * la saturation (un rose assombri reste rose : il ne grise pas). Valeurs : points de clarté OKLab (0,04 = 4 points).
 *
 * Lancement : flèche verte à côté de `object FairePartExploration` (en bas). Sans argument : les dix directions et
 * la référence, pour les deux designs, dans exports/faire-part-colombe/exploration/ (aperçus 141 mm seulement).
 */

import FairePartRendu.Finition

object FairePartDirections {
    /** Une direction : sa finition et ce qu'elle cherche à montrer. */
    data class Direction(val finition: Finition, val idee: String)

    private val U_PLOMBS = mapOf("principal" to 1.1, "secondaire" to 1.1, "contour" to 1.1)

    val TOUTES = listOf(
        Direction(Finition("E0", "Référence"), "Rendu actuel (G0), pour comparaison."),
        Direction(Finition("E1", "Lumière construite", lumiereCentre = 0.02, lumierePeripherie = -0.07, chroma = 1.04, nacre = true),
            "Une seule lumière, centrée sur le médaillon : le champ s'éclaire autour de la colombe, les pièces périphériques s'approfondissent vers les bords de la carte, sans griser (saturation conservée, +4 %)."),
        Direction(Finition("E2", "Dégradés directionnels", degradeDirectionnel = 0.05, degradeAnneaux = 0.06, nacre = true),
            "Chaque grande pièce s'éclaire du côté de la lumière (haut gauche) ; la couronne, la bande ou l'archivolte passent d'un bord intérieur clair à un bord extérieur soutenu : les surfaces se distinguent sans nouveau contour."),
        Direction(Finition("E3", "Papier superposé", ombres = 0.07, ombreColombe = 0.08, velours = 0.02, plombsUnis = true,
            epaisseurs = mapOf("principal" to 0.8, "secondaire" to 0.8, "contour" to 0.8)),
            "Lecture en papier découpé : chaque plan (fond, bande, couronne ou archivolte, colombe) projette une ombre fine sur le plan inférieur ; plombs réduits à un trait fin d'une seule teinte."),
        Direction(Finition("E4", "Rayonnement", rayons = 0.035, nbRayons = 32, lumiereCentre = 0.015, nacre = true),
            "Gloire ton sur ton : de larges rayons très doux partent du médaillon dans le champ et s'effacent avant la périphérie. Évoque l'hostie et le soleil sans ajouter de trait."),
        Direction(Finition("E5", "Joaillerie", filet = 0.07, distanceFilet = 2.6, perles = true, relief = 0.03, densiteAccent = 2.0, chroma = 1.06, nacre = true,
            epaisseurs = mapOf("principal" to 1.2, "secondaire" to 0.7, "contour" to 1.2), jonctions = true),
            "Serti : filet intérieur ton sur ton dans la couronne ou l'archivolte et dans le médaillon ; petites perles aux joints ; relief plus net sur les seules pièces d'accent ; couleurs un peu plus denses (+6 %)."),
        Direction(Finition("E6", "Minimaliste précis", degradeDirectionnel = 0.02, nacre = true, plombsUnis = true, epaisseurs = U_PLOMBS, jonctions = true, traitsColombe = true),
            "Très peu d'effets : une seule teinte et une seule épaisseur de plomb (1,1 u = 0,25 mm), jonctions fermées, dégradé à peine perceptible, colombe hiérarchisée, médaillon nacré."),
        Direction(Finition("E7", "Satin velouté", velours = 0.06, largeurVelours = 12.0, chroma = 1.03, nacre = true),
            "Surfaces veloutées : chaque pièce s'approfondit doucement vers ses bords sur environ 3 mm, centre lumineux ; rendu de coussin satiné, sans grain."),
        Direction(Finition("E8", "Illustration papier d'art", papier = 0.012, degradeDirectionnel = 0.03, velours = 0.025, plumage = 1.35, traitsColombe = true, ombreColombe = 0.05),
            "Illustration imprimée sur papier d'art : grain très fin (0,15 à 0,5 mm), dégradés doux, plumage un peu plus modelé, ombre légère sous la colombe."),
        Direction(Finition("E9", "Colombe mise en valeur", ombreColombe = 0.10, plumage = 1.4, traitsColombe = true, lumiereCentre = 0.03, lumierePeripherie = -0.04, nacre = true),
            "La colombe d'abord : ombre portée fine qui la détache du médaillon, plumage plus modelé, traits hiérarchisés, lumière concentrée autour d'elle."),
        Direction(Finition("E10", "Éditorial de luxe", degradeDirectionnel = 0.035, degradeAnneaux = 0.05, filet = 0.06, distanceFilet = 2.6, filetMedaillonSeul = true,
            ombreColombe = 0.06, nacre = true, traitsColombe = true, plombsUnis = true, epaisseurs = U_PLOMBS, jonctions = true),
            "Synthèse : plombs unis et précis, dégradés contrôlés, filet unique dans le médaillon, ombre fine de la colombe, médaillon nacré."),
    )
}

/** Programme de l'exploration : aperçus 141 mm de toutes les directions (ou de celles passées en arguments). */
object FairePartExploration {
    @JvmStatic
    fun main(args: Array<String>) {
        val dossier = java.io.File(args.getOrNull(0) ?: "exports/faire-part-colombe/exploration")
        val codes = args.drop(1)
        val dirs = FairePartDirections.TOUTES.filter { codes.isEmpty() || it.finition.code in codes }
        println("Exploration : ${dirs.size} directions × 2 designs, dans ${dossier.absolutePath}")
        for (rec in listOf("H11-A1", "F1-A").map { FairePartRecettes.recette(it) }) for (d in dirs) {
            val debut = System.currentTimeMillis()
            val f = java.io.File(dossier, "${rec.code}_${d.finition.code}_apercu_141mm_300ppp.png")
            FairePartOutils.ecrirePng(FairePartRendu.apercu(rec, d.finition), f)
            println("  ${f.name} — ${d.finition.titre} (${(System.currentTimeMillis() - debut) / 1000} s)")
        }
        println("Terminé.")
    }
}
/*
 * FairePartRecettes.kt — couleurs des faire-parts à la colombe (planche finale du 17 déc. 2026, plombs ajustés).
 * Une recette = une architecture, la couleur de chaque pièce de verre (aplat, ou dégradé vertical haut → bas sur la
 * hauteur de la pièce) et les trois couleurs de plomb. Épaisseurs de plomb communes : principal 1,3 u, joints 1,0 u,
 * contour du médaillon 1,2 u (1 u = 0,226 mm). Le disque (médaillon) reçoit une texture adoucie, comme l'hostie de C2.
 */

object FairePartRecettes {
    /** Couleur d'une pièce : aplat (haut == bas) ou dégradé vertical. */
    data class Teinte(val haut: String, val bas: String = haut)
    data class Recette(val code: String, val titre: String, val finaliste: Boolean, val architecture: String,
                       val pieces: Map<Int, Teinte>, val plombPrincipal: String, val plombJoints: String, val plombContour: String)

    val TOUTES = listOf(
        Recette("H11-A1", "H11-A1 — finaliste", true, "H11A3_A1", mapOf(
            0 to Teinte("#D87D9F"),  // couronne gauche
            1 to Teinte("#FAE3E7"),  // champ
            2 to Teinte("#F4C9D2"),  // haut
            3 to Teinte("#C65788"),  // couronne droite
            4 to Teinte("#E090AB"),  // bande int. montée droite
            5 to Teinte("#C65788"),  // bande ext. montée droite
            6 to Teinte("#EEBDC8"),  // dehors
            7 to Teinte("#EEBDC8"),  // coin haut droit
            8 to Teinte("#ECACBE"),  // couronne haut
            9 to Teinte("#9D4767"),  // clé int.
            10 to Teinte("#8C415A"),  // clé ext.
            11 to Teinte("#C65788"),  // bande int. bas droite
            12 to Teinte("#D87D9F"),  // bande ext. bas droite
            13 to Teinte("#D87D9F"),  // bande int. gauche
            14 to Teinte("#C65788"),  // bande ext. gauche
            15 to Teinte("#F8F0E5"),  // médaillon
        ), "#854259", "#AE7286", "#854259"),
        Recette("F1-A", "F1-A — finaliste", true, "F1_v3", mapOf(
            0 to Teinte("#F9E4E1"),  // bas de baie
            1 to Teinte("#EFBDC6"),  // côté bas gauche
            2 to Teinte("#F2C3C4"),  // base gauche
            3 to Teinte("#F4C9CF"),  // côté haut gauche
            4 to Teinte("#FBE7EA"),  // baie
            5 to Teinte("#F4C9CF"),  // côté haut droit
            6 to Teinte("#C56D97"),  // base droite
            7 to Teinte("#EFBDC6"),  // côté bas droit
            8 to Teinte("#F4C9CF"),  // écoinçon
            9 to Teinte("#D380A7"),  // archivolte gauche
            10 to Teinte("#D380A7"),  // archivolte droite
            11 to Teinte("#D380A7"),  // clé
            12 to Teinte("#F8F1E6"),  // médaillon
        ), "#9E4C72", "#BF7F99", "#9E4C72"),
        Recette("B2", "B2, plombs rose prune — finaliste", true, "H11A3_A1", mapOf(
            0 to Teinte("#DDA0AE"),  // couronne gauche
            1 to Teinte("#FCEEF0", "#F6DCE1"),  // champ
            2 to Teinte("#ECC3CC"),  // haut
            3 to Teinte("#C65788"),  // couronne droite
            4 to Teinte("#E9BBC5"),  // bande int. montée droite
            5 to Teinte("#E2AAB6"),  // bande ext. montée droite
            6 to Teinte("#E4B3BE"),  // dehors
            7 to Teinte("#E4B3BE"),  // coin haut droit
            8 to Teinte("#E2AAB6"),  // couronne haut
            9 to Teinte("#E2AAB6"),  // clé int.
            10 to Teinte("#C65788"),  // clé ext.
            11 to Teinte("#E9BBC5"),  // bande int. bas droite
            12 to Teinte("#E2AAB6"),  // bande ext. bas droite
            13 to Teinte("#E9BBC5"),  // bande int. gauche
            14 to Teinte("#E2AAB6"),  // bande ext. gauche
            15 to Teinte("#FBF1F2"),  // médaillon
        ), "#7F405E", "#9B647B", "#874A66"),
        Recette("H11-A", "H11-A — variante de H11-A1", false, "H11A3_A1", mapOf(
            0 to Teinte("#D87D9F"),  // couronne gauche
            1 to Teinte("#FAE3E7"),  // champ
            2 to Teinte("#F4C9D2"),  // haut
            3 to Teinte("#C65788"),  // couronne droite
            4 to Teinte("#D87D9F"),  // bande int. montée droite
            5 to Teinte("#C05583"),  // bande ext. montée droite
            6 to Teinte("#EEBDC8"),  // dehors
            7 to Teinte("#EEBDC8"),  // coin haut droit
            8 to Teinte("#ECACBE"),  // couronne haut
            9 to Teinte("#A34A6B"),  // clé int.
            10 to Teinte("#8C415A"),  // clé ext.
            11 to Teinte("#CB618D"),  // bande int. bas droite
            12 to Teinte("#B45079"),  // bande ext. bas droite
            13 to Teinte("#E090AB"),  // bande int. gauche
            14 to Teinte("#C65788"),  // bande ext. gauche
            15 to Teinte("#F8F0E5"),  // médaillon
        ), "#854259", "#AE7286", "#854259"),
        Recette("L5-C1", "L5-C1, plombs rose prune — réserve", false, "F1_v3", mapOf(
            0 to Teinte("#FBEAED"),  // bas de baie
            1 to Teinte("#E4B3BE"),  // côté bas gauche
            2 to Teinte("#DB9DAC"),  // base gauche
            3 to Teinte("#ECC3CC"),  // côté haut gauche
            4 to Teinte("#FCEEF0", "#F6DCE1"),  // baie
            5 to Teinte("#ECC3CC"),  // côté haut droit
            6 to Teinte("#D0899C"),  // base droite
            7 to Teinte("#E4B3BE"),  // côté bas droit
            8 to Teinte("#ECC3CC"),  // écoinçon
            9 to Teinte("#D0899C"),  // archivolte gauche
            10 to Teinte("#D0899C"),  // archivolte droite
            11 to Teinte("#D0899C"),  // clé
            12 to Teinte("#F6EEE2"),  // médaillon
        ), "#7F405E", "#9B647B", "#874A66")
    )

    fun recette(code: String) = TOUTES.firstOrNull { it.code == code } ?: error("Recette inconnue : $code")
}
import org.openrndr.math.Vector2
import kotlin.random.Random

// --------------------------------------------------
// SYSTÈME 1 — COMPOSITION
// "Qu'est-ce que l'artiste dessine ?"
// --------------------------------------------------
//
// Une composition ne dessine rien elle-même : elle produit une
// "guide" que le Système 2 (Segmentation) viendra découper en
// morceaux de verre. Séparer les deux permet de brancher des
// styles très différents (croix, ange, rosaces, champ de rayons...)
// sans toucher au reste du pipeline. Les systèmes du début (grille,
// nuage de sites et Voronoï, radial, Sunburst) ont été retirés le
// 10 déc. 2026 (historique Git).

sealed class CompositionGuide {

    /**
     * Un bras de la croix rayonnante : une fenêtre angulaire (centrée
     * sur centerDegrees, de largeur ±halfWidthDegrees) qui s'étend plus
     * loin que les rayons de lumière environnants (lengthRatio, en
     * proportion de maxRadius). Convention d'angle : 0=droite, 90=bas,
     * 180=gauche, 270=haut (coordonnées écran, y vers le bas).
     */
    data class ArmWindow(
        val name: String,
        val centerDegrees: Double,
        val halfWidthDegrees: Double,
        val lengthRatio: Double
    )

    /**
     * Croix rayonnante : moteur repris du Sunburst (rayons indépendants
     * depuis un centre), mais certains rayons sont désignés comme les
     * bras d'une croix (fenêtres angulaires fixes, plus longs, colorés
     * distinctement) tandis que les autres jouent le rôle de rayons de
     * lumière plus courts et colorés autour d'elle — voir
     * RadiantCrossSegmentationSystem (CroixRayonnante.kt) pour le détail.
     *
     * Volontairement PAS de découpe géométrique de la croix dans le
     * fond (ce qui demanderait une soustraction de polygones qu'on n'a
     * pas dans la boîte à outils) : la croix EST simplement un groupe
     * de rayons plus longs et d'une couleur distincte, ce qui donne le
     * même résultat visuel sans la complexité géométrique.
     */
    data class RadiantCross(
        val center: Vector2,
        val maxRadius: Double,
        val coreRadiusRatio: Double,
        val numberOfRays: Int,
        val angleIrregularity: Double,
        val minDivisionsPerRay: Int,
        val maxDivisionsPerRay: Int,
        val armWindows: List<ArmWindow>,
        val lightLengthMinRatio: Double,
        val lightLengthMaxRatio: Double
    ) : CompositionGuide()

    /**
     * Une aile de l'ange rayonnant : une fenêtre angulaire (même
     * convention d'angle que ArmWindow : 0=droite, 90=bas, 180=gauche,
     * 270=haut) découpée en featherCount plumes régulières.
     */
    data class WingWindow(
        val name: String,
        val centerDegrees: Double,
        val halfWidthDegrees: Double,
        val featherCount: Int
    )

    /**
     * Ange rayonnant : même moteur que RadiantCross (rayons depuis un
     * centre), mais le centre devient la POITRINE de l'ange (un petit
     * médaillon), et les rayons se répartissent ainsi :
     * - vers le bas, la ROBE (bodyWindow, découpée en bodyRayCount
     *   rayons) ;
     * - vers le haut, le COU (headWindow, jusqu'à
     *   headWindow.lengthRatio) puis la TÊTE : un disque posé sur le
     *   cou, entouré d'un NIMBE en deux pièces (gauche et droite) ;
     * - de part et d'autre, deux AILES levées (wingWindows), découpées
     *   en plumes de longueurs graduées ;
     * - dans les intervalles restants, des rayons de lumière ordinaires.
     * Les ailes partent ainsi des épaules, et non de la tête. Historique :
     * une première version faisait partir les ailes de la tête (elles se
     * lisaient comme des oreilles) ; une deuxième terminait le rayon du
     * haut par un simple arrondi (il se lisait comme une mitre, et le
     * médaillon clair de poitrine comme la tête). D'où le disque, le
     * nimbe, et un médaillon de poitrine sombre.
     *
     * Voir RadiantAngelSegmentationSystem (Ange.kt) pour le
     * détail de la forme des ailes et de la tête. Les longueurs
     * (…LengthRatio, …Ratio) sont exprimées en proportion de l'espace
     * entre le médaillon de poitrine et maxRadius, comme pour
     * RadiantCross.
     */
    data class RadiantAngel(
        val center: Vector2,
        val maxRadius: Double,
        val coreRadiusRatio: Double,

        // Rayons de lumière (tout ce qui n'est ni robe ni aile)
        val lightRayWidthDegrees: Double,
        val angleIrregularity: Double,
        val lightLengthMinRatio: Double,
        val lightLengthMaxRatio: Double,
        val lightMinDivisionsPerRay: Int,
        val lightMaxDivisionsPerRay: Int,

        // Robe
        val bodyWindow: ArmWindow,
        val bodyRayCount: Int,
        val bodyMinDivisionsPerRay: Int,
        val bodyMaxDivisionsPerRay: Int,

        // Cou et tête (headWindow.lengthRatio = longueur du cou)
        val headWindow: ArmWindow,
        val headFillRatio: Double,
        val haloRatio: Double,
        val headArcPoints: Int,

        // Ailes
        val wingWindows: List<WingWindow>,
        val wingLowerLengthRatio: Double,
        val wingPeakLengthRatio: Double,
        val wingPeakPosition: Double,
        val wingUpperEdgeRatio: Double,
        val wingCovertRatio: Double,
        val featherScallop: Double,
        val featherJitter: Double,
        val featherTipRatio: Double,
        val featherMinDivisions: Int,
        val featherMaxDivisions: Int,

        // Variante « robe liturgique » (voir RadiantAngelCompositionSystem)
        val showLightRays: Boolean,
        val robeUsesPalette: Boolean
    ) : CompositionGuide()


    // À venir : Symmetric(axes, ...), etc.
}

interface CompositionSystem {
    fun generate(
        width: Double,
        height: Double,
        targetRegions: Int,
        random: Random
    ): CompositionGuide
}
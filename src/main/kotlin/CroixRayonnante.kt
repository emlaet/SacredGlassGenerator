import kotlin.math.sqrt
import kotlin.random.Random
import org.openrndr.color.ColorRGBa
import org.openrndr.math.Vector2

// ==================================================
// CROIX RAYONNANTE — composition, découpe et couleurs
// ==================================================
//
// Tout le code propre à la croix rayonnante, regroupé ici le 10 déc. 2026
// (auparavant réparti entre Composition.kt, Segmentation.kt et Palette.kt),
// sans aucune modification : mêmes fonctions, mêmes tirages aléatoires,
// dans le même ordre.
//
// Principe : moteur repris du Sunburst (rayons indépendants depuis un
// centre), mais certains rayons sont désignés comme les bras d'une croix
// latine (plus longs, de teinte imposée) tandis que les autres jouent le
// rôle de rayons de lumière plus courts et colorés autour d'elle ; un
// médaillon au centre (« hostie » ou teinte de la saison, MedallionMode).
//
// Les autres croix (tréflée, celtique, rondouillarde) ont une autre
// logique — découpe d'un plan par des lignes (Arrangement.kt) — et leurs
// propres fichiers : Shapedcross.kt et Roundedpatterns.kt. L'ange
// rayonnant, dérivé de la croix rayonnante, est dans Ange.kt.
//
// Restent ailleurs, parce qu'ils sont partagés :
// - CompositionGuide.RadiantCross et CompositionGuide.ArmWindow
//   (Composition.kt) ;
// - les outils de rayons communs à l'ange et aux croix
//   dessinées (Segmentation.kt) : generateRayAngleBoundaries,
//   generateRayRadii, clipToCanvas, angularDistanceDegrees ;
// - les teintes des bras et du médaillon de chaque palette (Palette.kt) ;
// - les champs crossArmShades et crossMedallionShades de VitrailConfig
//   (Renderer.kt).
//
// Recette : config dans TemplateProgram.kt (radiantCrossComposition +
// RadiantCrossSegmentationSystem()).

// --------------------------------------------------
// COMPOSITION
// --------------------------------------------------

/**
 * Composition croix rayonnante : place le centre (le point de
 * croisement) légèrement au-dessus du centre du canevas — comme une
 * vraie croix latine, dont le bras du bas est plus long que celui du
 * haut — et fixe les quatre fenêtres angulaires des bras par défaut.
 *
 * maxRadius est volontairement plus petit que la distance aux coins
 * du canevas (contrairement à Sunburst, qui vise le plein cadre) :
 * l'emblème doit tenir avec une marge de fond visible autour, pas
 * déborder jusqu'aux bords.
 */
class RadiantCrossCompositionSystem(
    private val coreRadiusRatio: Double = 0.09,
    private val numberOfRays: Int = 30,
    private val angleIrregularity: Double = 0.30,
    private val minDivisionsPerRay: Int = 2,
    private val maxDivisionsPerRay: Int = 4,
    private val lightLengthMinRatio: Double = 0.25,
    private val lightLengthMaxRatio: Double = 0.50,
    private val armWindows: List<CompositionGuide.ArmWindow> = listOf(
        CompositionGuide.ArmWindow("haut", 270.0, 17.0, 0.62),
        CompositionGuide.ArmWindow("bas", 90.0, 17.0, 1.00),
        CompositionGuide.ArmWindow("gauche", 180.0, 17.0, 0.78),
        CompositionGuide.ArmWindow("droite", 0.0, 17.0, 0.78)
    )
) : CompositionSystem {

    override fun generate(
        width: Double,
        height: Double,
        targetRegions: Int,
        random: Random
    ): CompositionGuide {

        val center = Vector2(width / 2.0, height * 0.42)
        val maxRadius = minOf(width, height) * 0.46

        return CompositionGuide.RadiantCross(
            center = center,
            maxRadius = maxRadius,
            coreRadiusRatio = coreRadiusRatio,
            numberOfRays = numberOfRays,
            angleIrregularity = angleIrregularity,
            minDivisionsPerRay = minDivisionsPerRay,
            maxDivisionsPerRay = maxDivisionsPerRay,
            armWindows = armWindows,
            lightLengthMinRatio = lightLengthMinRatio,
            lightLengthMaxRatio = lightLengthMaxRatio
        )
    }
}

// --------------------------------------------------
// DÉCOUPE (SEGMENTATION)
// --------------------------------------------------

/** Le bras dont la fenêtre angulaire contient angleDegrees, ou null (rayon de lumière). */
fun classifyAngle(
    angleDegrees: Double,
    armWindows: List<CompositionGuide.ArmWindow>
): CompositionGuide.ArmWindow? {

    for (arm in armWindows) {
        if (angularDistanceDegrees(angleDegrees, arm.centerDegrees) <= arm.halfWidthDegrees) {
            return arm
        }
    }

    return null
}

/**
 * Découpage en croix rayonnante : des rayons émanant d'un centre, chacun
 * subdivisé INDÉPENDAMMENT des autres (nombre de divisions et position
 * des rayons de coupure propres à chaque rayon). La longueur de chaque
 * rayon dépend de sa classification : un rayon dans une fenêtre
 * d'ArmWindow s'étend jusqu'à arm.lengthRatio × maxRadius (les "bras" de
 * la croix, plus longs et réguliers) ; les autres s'étendent jusqu'à une
 * longueur aléatoire entre lightLengthMinRatio et lightLengthMaxRatio ×
 * maxRadius (les "rayons de lumière", plus courts et irréguliers).
 *
 * Attend une CompositionGuide.RadiantCross.
 *
 * (Moteur repris du Sunburst, retiré le 10 déc. 2026 ; sa documentation
 * est reprise ici, l'ange y renvoie aussi.)
 *
 * Subdivision indépendante : c'est la correction de l'échec du style
 * radial du début (maillage rayons × anneaux qui partageait les mêmes
 * rayons de coupure sur tout le pourtour, d'où l'effet « toile
 * d'araignée » mécanique) : ici chaque secteur angulaire choisit ses
 * propres coupures, les frontières ne s'alignent jamais en cercles
 * concentriques. Les largeurs angulaires des rayons sont elles-mêmes
 * irrégulières (angleIrregularity).
 *
 * Le médaillon central est UNE SEULE cellule (le polygone du cercle
 * intérieur, pas un triangle par rayon) : coloré uniformément en
 * post-traitement (applyRadiantCrossColors), il se lit comme un vrai
 * disque, sans traits de plomb internes qui trahiraient la structure en
 * rayons sous-jacente.
 *
 * Maillage CONFORME aux frontières entre secteurs voisins : deux
 * secteurs adjacents ont des rayons de coupure indépendants (c'est
 * voulu), mais leur frontière angulaire commune est reconstruite avec
 * l'union triée des points de coupure des deux côtés, pour que les
 * segments produits aient exactement les mêmes extrémités de part et
 * d'autre. Sans ça, la frontière partagée est dessinée deux fois avec
 * des points d'arrêt différents, chaque version avec sa propre
 * courbure indépendante — visible à l'usage comme un trait sombre
 * anormalement épais ou dédoublé à certains endroits. Vérifié sur un
 * maillage de test : chaque arête interne partagée apparaît
 * exactement 2 fois après ce correctif (donc correctement dédupliquée
 * par edgeKey), jamais avec des extrémités décalées.
 */
class RadiantCrossSegmentationSystem : SegmentationSystem {

    override fun segment(
        guide: CompositionGuide,
        width: Double,
        height: Double,
        random: Random
    ): List<List<Vector2>> {

        require(guide is CompositionGuide.RadiantCross) {
            "RadiantCrossSegmentationSystem nécessite une CompositionGuide.RadiantCross"
        }

        val coreRadius = guide.maxRadius * guide.coreRadiusRatio

        val angleBoundaries = generateRayAngleBoundaries(
            guide.numberOfRays,
            guide.angleIrregularity,
            random
        )

        val cells = mutableListOf<List<Vector2>>()

        // Médaillon central : une seule cellule (voir la documentation
        // de la classe).
        val corePolygon = (0 until guide.numberOfRays).map { i ->
            val angle = angleBoundaries[i]
            Vector2(
                guide.center.x + kotlin.math.cos(angle) * coreRadius,
                guide.center.y + kotlin.math.sin(angle) * coreRadius
            )
        }

        val clippedCore = clipToCanvas(corePolygon, width, height)
        if (clippedCore.size >= 3) {
            cells.add(clippedCore)
        }

        // Longueur de CHAQUE rayon, déterminée AVANT la génération des
        // subdivisions (nécessaire pour le maillage conforme ci-dessous,
        // qui doit connaître les points de coupure des deux voisins
        // avant de construire les cellules d'un rayon donné).
        val rayOuterRadii = (0 until guide.numberOfRays).map { i ->
            val a0 = angleBoundaries[i]
            val a1 = angleBoundaries[i + 1]
            val centerAngleDeg = Math.toDegrees((a0 + a1) / 2.0).let {
                if (it < 0.0) it + 360.0 else it
            } % 360.0

            val arm = classifyAngle(centerAngleDeg, guide.armWindows)

            if (arm != null) {
                coreRadius + (guide.maxRadius - coreRadius) * arm.lengthRatio
            } else {
                val lengthRatio = random.nextDouble(guide.lightLengthMinRatio, guide.lightLengthMaxRatio)
                coreRadius + (guide.maxRadius - coreRadius) * lengthRatio
            }
        }

        val rayRadii = (0 until guide.numberOfRays).map { i ->
            generateRayRadii(
                coreRadius,
                rayOuterRadii[i],
                guide.minDivisionsPerRay,
                guide.maxDivisionsPerRay,
                random
            )
        }

        for (i in 0 until guide.numberOfRays) {

            val a0 = angleBoundaries[i]
            val a1 = angleBoundaries[i + 1]

            val radii = rayRadii[i]

            // Maillage conforme aux frontières partagées — voir la note
            // détaillée dans la documentation de la classe pour le
            // mécanisme complet du défaut évité ici (traits doublés aux
            // frontières entre secteurs voisins). Fonctionne aussi bien
            // quand les deux voisins ont des longueurs de rayon très
            // différentes (un bras long à côté d'un rayon de lumière
            // court) : au-delà de la longueur du plus court des deux,
            // il n'y a plus de cellule voisine à faire correspondre, le
            // filtre par intervalle [rLow, rHigh] exclut naturellement
            // les points hors de portée.
            val leftNeighborRadii = rayRadii[(i - 1 + guide.numberOfRays) % guide.numberOfRays]
            val rightNeighborRadii = rayRadii[(i + 1) % guide.numberOfRays]

            val leftBoundary = (leftNeighborRadii + radii).distinct().sorted()
            val rightBoundary = (radii + rightNeighborRadii).distinct().sorted()

            for (j in 0 until radii.size - 1) {

                val rLow = radii[j]
                val rHigh = radii[j + 1]

                val leftPoints = leftBoundary
                    .filter { it >= rLow && it <= rHigh }
                    .map { r -> Vector2(guide.center.x + kotlin.math.cos(a0) * r, guide.center.y + kotlin.math.sin(a0) * r) }

                val rightPoints = rightBoundary
                    .filter { it >= rLow && it <= rHigh }
                    .map { r -> Vector2(guide.center.x + kotlin.math.cos(a1) * r, guide.center.y + kotlin.math.sin(a1) * r) }

                val polygon = leftPoints + rightPoints.reversed()

                val clipped = clipToCanvas(polygon, width, height)
                if (clipped.size >= 3) {
                    cells.add(clipped)
                }
            }
        }

        return cells
    }
}

// --------------------------------------------------
// COULEURS (POST-TRAITEMENT APRÈS LA PALETTE)
// --------------------------------------------------

/**
 * Force les couleurs des éléments structurels de la croix rayonnante,
 * APRÈS le tirage normal du PaletteSystem : les bras vers armShades
 * (blanc cassé, constant selon les saisons), le médaillon vers
 * medallionShades (crème ou "cœur sombre réservé" de la saison, selon
 * MedallionMode). Sans ce forçage, un bras ou le médaillon pourrait
 * piocher au hasard la même famille que les rayons et se fondre dans
 * le décor.
 *
 * Ce n'est pas un PaletteSystem générique : c'est une signature
 * visuelle propre à ce style de composition. Elle modifie cellColors
 * sur place.
 *
 * ⚠ Reproductibilité : cette fonction consomme des tirages de random
 * (une nuance par cellule de bras ou de médaillon). Elle doit rester
 * appelée au même moment du pipeline — juste après
 * paletteSystem.assignColors() et avant
 * glassSystem.assignMaterialVariation() — sinon un même seed ne
 * produira plus la même œuvre.
 *
 * Classification : une cellule est dans le médaillon si son centroïde
 * est à moins de 1.05 × coreRadius du centre ; sinon, elle est dans un
 * bras si l'angle de son centroïde tombe dans une ArmWindow
 * (classifyAngle, plus haut).
 */
fun applyRadiantCrossColors(
    guide: CompositionGuide.RadiantCross,
    cells: List<List<Vector2>>,
    cellColors: MutableList<ColorRGBa>,
    armShades: List<ColorRGBa>,
    medallionShades: List<ColorRGBa>,
    random: Random
) {

    val coreRadius = guide.maxRadius * guide.coreRadiusRatio

    cells.forEachIndexed { index, cell ->

        val centroid = polygonCentroid(cell)

        val dx = centroid.x - guide.center.x
        val dy = centroid.y - guide.center.y
        val distanceFromCenter = sqrt(dx * dx + dy * dy)

        val isMedallion = distanceFromCenter < coreRadius * 1.05

        if (isMedallion) {
            cellColors[index] = medallionShades[random.nextInt(medallionShades.size)]
        } else {
            val angleDegrees = Math.toDegrees(kotlin.math.atan2(dy, dx)).let {
                if (it < 0.0) it + 360.0 else it
            } % 360.0
            val isArm = classifyAngle(angleDegrees, guide.armWindows) != null

            if (isArm) {
                cellColors[index] = armShades[random.nextInt(armShades.size)]
            }
        }
    }
}
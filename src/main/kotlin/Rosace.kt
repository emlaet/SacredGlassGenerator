import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryCollection
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.geom.util.AffineTransformation
import org.locationtech.jts.operation.buffer.BufferOp
import org.locationtech.jts.operation.buffer.BufferParameters
import org.locationtech.jts.operation.overlayng.OverlayNG
import org.locationtech.jts.operation.overlayng.OverlayNGRobust
import org.locationtech.jts.operation.polygonize.Polygonizer
import org.openrndr.color.ColorRGBa
import org.openrndr.draw.Drawer
import org.openrndr.draw.LineCap
import org.openrndr.draw.isolated
import org.openrndr.math.Vector2
import org.openrndr.shape.Segment2D
import org.openrndr.shape.ShapeContour
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// --------------------------------------------------
// ROSACE RAYONNANTE (remplage gothique en pierre + vitrail au plomb)
// --------------------------------------------------
//
// Une nouvelle famille de composition, avec sa propre logique (règle 7) :
// la composition n'est PAS tirée au hasard, elle est construite comme un
// maître verrier et un tailleur de pierre l'auraient tracée au compas.
//
// Paramètre principal : rotations = nombre de secteurs identiques (3 à 48).
// Toute la géométrie en découle :
// - anneau intérieur : une grande lancette par secteur, subdivisée
//   récursivement (remplage en Y : deux sous-lancettes surmontées d'un
//   oculus à trèfle, puis de nouveau deux dans chacune tant qu'elles sont
//   assez larges) ;
// - anneau extérieur : lancettes d'environ 15° coiffées d'un trèfle, avec
//   un quadrilobe entre chaque tête ;
// - centre : oculus polylobé (à partir d'environ 16 rotations, entouré
//   d'une petite couronne de lancettes).
//
// Pierre : les barres du remplage sont des lignes épaissies (trois
// largeurs : principales, secondaires, fines) puis réunies ; les vitraux
// sont les ouvertures laissées par la pierre. Chaque ouverture est ensuite
// découpée en pièces de verre (filet de bordure + réseau de losanges pour
// les lancettes).
//
// SYMÉTRIE STRICTE, PAR CONSTRUCTION : seule une demi-secteur est découpée ;
// chaque pièce est ensuite recopiée par les 2 × rotations transformations du
// groupe diédral (rotations + miroir). Les pièces homologues ont donc
// exactement les mêmes plombs ; leurs couleurs ne dépendent que de leur
// type, de leur position et de la parité du secteur (alternance de deux
// couleurs d'un secteur à l'autre si rotations est pair).
//
// Aucun tirage aléatoire : la rosace ne dépend que de ses réglages (le seed
// ne change que la matière du verre). Prototype validé en Python
// (claude/prototype_rosace_rayonnante.py, documents du projet), porté à
// l'identique avec JTS (Java Topology Suite, dépendance Gradle jts-core).
//
// Unités : la rosace est construite dans un cercle de rayon 1 (bord
// extérieur de la pierre), puis placée dans le canevas.

// ================================================================ pièces

/** Une pièce de verre de la rosace, en unités de la rosace (rayon 1). */
class RosacePiece(
    val polygon: Polygon,
    /** Type d'ouverture (sub_lancet, lancet2, arch_spandrel, head_core1…). */
    val kind: String,
    /** Rôle de la pièce dans l'ouverture (field0/1, fillet0/1, plain, core…). */
    val role: String,
    /** Angle de l'axe de l'ouverture (pour l'alternance des secteurs). */
    val angle: Double
)

/** Un plomb d'une épaisseur particulière (hiérarchie des plombs), en pixels du cadre. */
class RosaceLeadLine(
    val points: List<Vector2>,
    val closed: Boolean,
    /** Épaisseur en multiple de LeadStyle.width (la largeur de la recette). */
    val factor: Double
)

/** La rosace découpée, en coordonnées du canevas. */
class RosaceGuide(
    /** Les pièces de verre, en pixels du cadre (une cellule par pièce). */
    val pieces: List<List<Vector2>>,
    /** La géométrie d'origine (en unités) : sert au calcul des couleurs ;
     *  null pour les dessins B et C (RosaceStyles.kt), dont chaque pièce
     *  porte directement son rôle de couleur (RosacePiece.role). */
    val geometry: RosaceGeometry?,
    /** Les mêmes pièces en unités, dans le même ordre que pieces. */
    val unitPieces: List<RosacePiece>,
    /** Centre de la rosace, en pixels du cadre. */
    val center: Vector2,
    /** Rayon extérieur de la pierre, en pixels du cadre. */
    val radius: Double,
    /** Remplage en pierre sous le verre (false : dessins C, tout en verre). */
    val hasStone: Boolean = true,
    /** Épaisseur des plombs entre les pièces, en multiple de LeadStyle.width
     *  (dessins B et C : 0,6, les plombs fins ; les plombs plus épais sont
     *  dans leadLines). */
    val cellLeadFactor: Double = 1.0,
    /** Plombs plus épais (structure, secondaires), tracés par-dessus les
     *  plombs fins ; vide pour la rosace rayonnante et le dessin A. */
    val leadLines: List<RosaceLeadLine> = emptyList()
) : CompositionGuide()

/**
 * Rosace rayonnante.
 * - rotations : nombre de secteurs identiques, de 3 à 48 (12 par défaut).
 *   Pair : les trèfles alternent de couleur d'un secteur à l'autre.
 * - sizeRatio : diamètre de la rosace en part du petit côté du cadre.
 * - orientationDegrees : direction de l'axe du premier secteur dans le
 *   canevas (−90 = vers le haut : la rosace a toujours un axe vertical).
 */
data class RosaceCompositionSystem(
    val rotations: Int = 12,
    val sizeRatio: Double = 0.96,
    val orientationDegrees: Double = -90.0
) : CompositionSystem {

    override fun generate(width: Double, height: Double, targetRegions: Int, random: Random): CompositionGuide {
        return placeRosace(RosaceGeometry.of(rotations), width, height, sizeRatio, orientationDegrees)
    }
}

/**
 * Rosace A — MÉDIÉVALE SOBRE (dessin retenu le 1er nov. 2026). Le même
 * remplage que la rosace rayonnante, réduit à son architecture :
 * - plus de réseau de losanges ni de filets de bordure : les lancettes sont
 *   coupées en grands panneaux par des traverses ;
 * - plus de quadrilobes au bord : les meneaux de la couronne vont jusqu'au
 *   cercle extérieur ;
 * - oculus central agrandi (× 1,45), découpé en un cœur rond et une pièce
 *   par lobe.
 * Environ 300 pièces pour 12 rotations (contre près de 2 600). Couleurs :
 * une RosacePalette (VitrailConfig.rosacePalette), pas un RosaceScheme.
 * Mêmes réglages que RosaceCompositionSystem ; prototype : design_A2 de
 * claude/prototype_rosace_trois_styles.py (documents du projet).
 */
data class MedievalRosaceCompositionSystem(
    val rotations: Int = 12,
    val sizeRatio: Double = 0.96,
    val orientationDegrees: Double = -90.0,
    /** Diamètre du médaillon central (polylobe et cœur), en multiple de celui
     *  du prototype validé : 1,10 = agrandi de 10 % (brief du 2 nov. 2026). */
    val medallionScale: Double = 1.10,
    /** Hauteur des panneaux des lancettes de l'étoile (traverses), en unités
     *  de la rosace : 0,09 dans le prototype (3 panneaux par lancette) ;
     *  0,15 = 2 panneaux, une étoile plus aérée (brief du 2 nov. 2026). */
    val starPanelHeight: Double = 0.15,
    /** Épaisseur de la pierre, en multiple de celle du dessin validé (1,0).
     *  Moins de 1 : remplage plus fin (ornement en verre clair, où pierre et
     *  plombs sont d'une seule couleur). */
    val stoneScale: Double = 1.0
) : CompositionSystem {

    override fun generate(width: Double, height: Double, targetRegions: Int, random: Random): CompositionGuide {
        val geometry = RosaceGeometry.of(rotations, sober = true, medallionScale = medallionScale, starPanelHeight = starPanelHeight, stoneScale = stoneScale)
        return placeRosace(geometry, width, height, sizeRatio, orientationDegrees)
    }
}

/**
 * Passage des unités de la rosace (rayon 1, axe du premier secteur sur
 * l'angle 0) aux pixels du cadre : rosace centrée, de diamètre sizeRatio ×
 * le petit côté, premier axe orienté selon orientationDegrees.
 */
class RosacePlacement(width: Double, height: Double, sizeRatio: Double, orientationDegrees: Double) {
    val center = Vector2(width / 2.0, height / 2.0)
    val radius = 0.5 * min(width, height) * sizeRatio
    private val co = cos(orientationDegrees * PI / 180.0)
    private val so = sin(orientationDegrees * PI / 180.0)

    fun map(u: Double, v: Double) = Vector2(center.x + radius * (u * co - v * so), center.y + radius * (u * so + v * co))

    /** Contour d'un polygone (anneau fermé : le dernier point, qui répète le premier, est omis). */
    fun cell(p: Polygon): List<Vector2> {
        val coords = p.exteriorRing.coordinates
        return (0 until coords.size - 1).map { k -> map(coords[k].x, coords[k].y) }
    }
}

/** Place une géométrie de rosace (unités, rayon 1) au centre du cadre. */
private fun placeRosace(
    geometry: RosaceGeometry, width: Double, height: Double, sizeRatio: Double, orientationDegrees: Double
): RosaceGuide {
    val pl = RosacePlacement(width, height, sizeRatio, orientationDegrees)
    val pieces = geometry.pieces.map { pl.cell(it.polygon) }
    return RosaceGuide(pieces, geometry, geometry.pieces, pl.center, pl.radius)
}

/** Les pièces de la rosace, telles que construites (une par cellule). */
class RosaceSegmentationSystem : SegmentationSystem {
    override fun segment(guide: CompositionGuide, width: Double, height: Double, random: Random): List<List<Vector2>> {
        require(guide is RosaceGuide) { "RosaceSegmentationSystem nécessite un RosaceGuide (une des rosaces de Rosace.kt ou RosaceStyles.kt)" }
        return guide.pieces
    }
}

// ================================================================ couleurs

/**
 * Jeu de couleurs d'une rosace. Les paires (a, b) alternent : d'un secteur
 * à l'autre (champ des lancettes, trèfles), ou d'une pièce à l'autre (filet
 * de bordure). Les teintes sont des valeurs de départ, à ajuster à l'œil
 * après le rendu du verre.
 */
data class RosaceScheme(
    val name: String,
    /** Champ des lancettes de l'anneau extérieur (losanges alternés). */
    val outerField: Pair<ColorRGBa, ColorRGBa>,
    /** Champ des sous-lancettes de l'anneau intérieur. */
    val innerField: Pair<ColorRGBa, ColorRGBa>,
    /** Filet de bordure des lancettes (petites pièces alternées). */
    val fillet: Pair<ColorRGBa, ColorRGBa>,
    /** Cœur de l'oculus central. */
    val core: ColorRGBa,
    /** Couronne intérieure de l'oculus central (et écoinçons de sa couronne de lancettes). */
    val oculusInner: ColorRGBa,
    /** Lobes de l'oculus central (et lancettes de sa couronne). */
    val oculusOuter: ColorRGBa,
    /** Fond entre les grandes lancettes de l'anneau intérieur. */
    val innerSpandrel: ColorRGBa,
    /** Petits écoinçons près du bord. */
    val outerSpandrel: ColorRGBa,
    /** Trèfles et quadrilobes : couleurs alternées. */
    val foil: Pair<ColorRGBa, ColorRGBa>,
    /** Lunules autour des trèfles et quadrilobes. */
    val lune: ColorRGBa,
    /** Pétale autour de l'oculus de tête (une seule couleur). */
    val petal: ColorRGBa,
    /** Autres pièces (par sécurité). */
    val plain: ColorRGBa,
    /** Pierre du remplage. */
    val stone: ColorRGBa = ColorRGBa.fromHex("#C9C1B2"),
    /** Losanges des pétales et des écoinçons en deux nuances (claire et
     *  foncée) ; false pour un verre uniforme (pierre et plomb seuls). */
    val shadedFields: Boolean = true,
    /** Couleur des plombs propre à cette palette (null : celle de la
     *  recette, noir par défaut). Utilisée par rosaceRecipe, TemplateProgram.kt :
     *  color = rosaceScheme.lead ?: config.leadStyle.color. */
    val lead: ColorRGBa? = null
)

object RosaceSchemes {
    private fun c(hex: String) = ColorRGBa.fromHex(hex)

    /** Dominante bleu et rouge, inspirée des grandes rosaces gothiques
     *  (interprétation libre, pas un relevé de couleurs). */
    val CATHEDRALE = RosaceScheme(
        name = "Cathédrale",
        outerField = c("#1E3F8F") to c("#24499C"),
        innerField = c("#A3162A") to c("#8E1424"),
        fillet = c("#E9E2C8") to c("#A3162A"),
        core = c("#E3B23C"),
        oculusInner = c("#E3B23C"),
        oculusOuter = c("#A3162A"),
        innerSpandrel = c("#1A2F6B"),
        outerSpandrel = c("#A3162A"),
        foil = c("#E3B23C") to c("#E9E2C8"),
        lune = c("#1E3F8F"),
        petal = c("#2E5AAE"),
        plain = c("#1A2F6B")
    )

    /** Temps ordinaire : VERT dominant (anneau extérieur, pétales, fonds), en
     *  dialogue avec un BLEU (étoile de l'anneau intérieur, petits écoinçons),
     *  comme le bleu et le rouge de CATHEDRALE ; ors en accents. Verts de
     *  LiturgicalPalettes.ORDINAIRE ; bleus de CATHEDRALE (#2E5AAE, #1E3F8F) et
     *  #284F99 (variante plus sombre). Première version (oct. 2026), jugée trop
     *  monochrome : anneau intérieur vert clair #7FB069 / #72A25D. */
    val ORDINAIRE = RosaceScheme(
        name = "Ordinaire",
        outerField = c("#3C7A4E") to c("#356D45"),
        innerField = c("#2E5AAE") to c("#284F99"),
        fillet = c("#C9DDB0") to c("#1E3F8F"),
        core = c("#D9A441"),
        oculusInner = c("#D9A441"),
        oculusOuter = c("#1E3F8F"),
        innerSpandrel = c("#1F4D33"),
        outerSpandrel = c("#1E3F8F"),
        foil = c("#D9A441") to c("#E4EED6"),
        lune = c("#1F4D33"),
        petal = c("#4E8F5E"),
        plain = c("#1F4D33")
    )

    /** Avent, Carême : VIOLET dominant, en dialogue avec un AMBRE (étoile de
     *  l'anneau intérieur, petits écoinçons) — la couleur complémentaire du
     *  violet, la lumière attendue. Violets de LiturgicalPalettes.AVENT ;
     *  nouvelles teintes #C8902E / #B5802A (ambre) et #7A4C8C (pétales).
     *  Première version (oct. 2026), jugée terne : anneau intérieur lilas
     *  #9B7BB8 / #8A6AA8, fonds gris cendre #9B9490. */
    val AVENT = RosaceScheme(
        name = "Avent",
        outerField = c("#5B3168") to c("#4C295A"),
        innerField = c("#C8902E") to c("#B5802A"),
        fillet = c("#D9CBE0") to c("#5B3168"),
        core = c("#D9A441"),
        oculusInner = c("#EDE4F2"),
        oculusOuter = c("#3D2645"),
        innerSpandrel = c("#3D2645"),
        outerSpandrel = c("#B5802A"),
        foil = c("#D9A441") to c("#EDE4F2"),
        lune = c("#3D2645"),
        petal = c("#7A4C8C"),
        plain = c("#3D2645")
    )

    /** Rouge (Passion, Pentecôte, martyrs) : ROUGE RUBIS dominant (ni orangé
     *  ni rose), en dialogue avec un BLEU CANARD (étoile de l'anneau
     *  intérieur, petits écoinçons, comme le fond RayField de la saison) ;
     *  ors en accents. Grenat #5C1220 de LiturgicalPalettes.ROUGE ; nouvelles
     *  teintes #A61B22 / #911820 (rubis), #B8262E (pétales), #1E5D66 / #19505A
     *  (bleu canard), #EDE3C8 (crème). Première version (oct. 2026), jugée
     *  trop orangée au centre puis mauve et fuchsia : écarlate #A6242E,
     *  vermillon #D6491F. */
    val ROUGE = RosaceScheme(
        name = "Rouge",
        outerField = c("#A61B22") to c("#911820"),
        innerField = c("#1E5D66") to c("#19505A"),
        fillet = c("#EDE3C8") to c("#1E5D66"),
        core = c("#D9A441"),
        oculusInner = c("#D9A441"),
        oculusOuter = c("#1E5D66"),
        innerSpandrel = c("#5C1220"),
        outerSpandrel = c("#1E5D66"),
        foil = c("#D9A441") to c("#EDE3C8"),
        lune = c("#5C1220"),
        petal = c("#B8262E"),
        plain = c("#5C1220")
    )

    /** Blanc lumineux (Noël, Pâques) : teintes de LiturgicalPalettes.NOEL,
     *  sans aucune nouvelle teinte. Comme pour les autres familles, les ocres
     *  restent près du centre et les blancs vont vers l'extérieur ; l'ocre
     *  foncé (#906C28) ne sert qu'aux petites lunules, pour donner un peu de
     *  profondeur. */
    val NOEL = RosaceScheme(
        name = "Noël (blanc lumineux)",
        outerField = c("#FBF8F1") to c("#F4F1EA"),
        innerField = c("#EFD49A") to c("#F4E3BD"),
        fillet = c("#ECE0C6") to c("#D9A441"),
        core = c("#D9A441"),
        oculusInner = c("#EFD49A"),
        oculusOuter = c("#D9A441"),
        innerSpandrel = c("#E9EEF1"),
        outerSpandrel = c("#EFD49A"),
        foil = c("#D9A441") to c("#FBF8F1"),
        lune = c("#906C28"),
        petal = c("#ECE0C6"),
        plain = c("#F4F1EA")
    )

    /** Rose (Gaudete, Laetare), pensée pour un intérieur contemporain : ROSE
     *  POUDRÉ dominant, en dialogue avec un BLEU NUIT (étoile de l'anneau
     *  intérieur, petits écoinçons, lunules) ; ocre et blush en accents.
     *  Toutes les teintes sont nouvelles. Versions précédentes, jugées « rose bonbon » puis « vieillottes » :
     *  #A84D6B / #D47A93, puis vieux rose #8C4F6C et vert sauge #4F7F6E.
     *  À REMPLACER plus tard par une palette tirée des palettes retenues pour
     *  Gaudete et Laetare (RosacePalettes, plus bas). Les quatorze essais roses
     *  du 28 oct. 2026 (ROSE_RICHE_1 à 4, ROSE_JOIE…, ROSE_SAUGE, ROSE_PETROLE,
     *  ROSE_ARDOISE, ROSE_OLIVE, ROSE_LAITON) ont été retirés le 1er nov. 2026 :
     *  aucun n'a été retenu (historique dans « Récapitulatif rosaces
     *  2026-11-01 », documents du projet). */
    val ROSE = RosaceScheme(
        name = "Rose",
        outerField = c("#C27A92") to c("#B06E85"),
        innerField = c("#26345E") to c("#1F2B4E"),
        fillet = c("#F2D7DE") to c("#26345E"),
        core = c("#D9A441"),
        oculusInner = c("#F2D7DE"),
        oculusOuter = c("#26345E"),
        innerSpandrel = c("#7A3550"),
        outerSpandrel = c("#26345E"),
        foil = c("#D9A441") to c("#F7E6EA"),
        lune = c("#26345E"),
        petal = c("#D898AC"),
        plain = c("#7A3550")
    )

    // VERT, CRAMOISI ET AMBRE (28 oct. 2026) — palette HORS SAISON LITURGIQUE,
    // gardée comme CATHEDRALE pour d'autres motifs ; d'après une image de référence
    // envoyée par Astrea (vitrail en arc : fleur cramoisie et prune sur fond
    // vert olive sombre, traits ambre) : teintes relevées sur l'image puis
    // arrondies. La pierre ambre (#D99A3E) joue le rôle des traits dorés de
    // l'image ; les plombs restent noirs (des plombs ambre sur plus de 2 000
    // pièces couvraient tout le vitrail d'or). Fond conseillé autour : presque
    // noir (#15140E). L'ambre est une couleur imprimée comme les autres (un
    // ocre), pas une encre métallisée.

    /** Vert olive sombre dans l'anneau extérieur, étoile cramoisie au
     *  centre (comme la fleur sur le fond vert de l'image), pétales prune
     *  (#6E3B52), trèfles et bordures ambre ; pierre ambre. */
    val VERT_CRAMOISI = RosaceScheme(
        name = "Vert et cramoisi",
        outerField = c("#3C4029") to c("#33361F"),
        innerField = c("#901F3D") to c("#7E1531"),
        fillet = c("#E49931") to c("#5A1121"),
        core = c("#EAA639"),
        oculusInner = c("#901F3D"),
        oculusOuter = c("#262418"),
        innerSpandrel = c("#262418"),
        outerSpandrel = c("#5A1121"),
        foil = c("#EAA639") to c("#901F3D"),
        lune = c("#262418"),
        petal = c("#6E3B52"),
        plain = c("#262418"),
        stone = c("#D99A3E")
    )

    /** L'inverse : anneau extérieur cramoisi, étoile vert olive ;
     *  pierre ambre. */
    val CRAMOISI_VERT = RosaceScheme(
        name = "Cramoisi et vert",
        outerField = c("#901F3D") to c("#7E1531"),
        innerField = c("#3C4029") to c("#33361F"),
        fillet = c("#E49931") to c("#262418"),
        core = c("#EAA639"),
        oculusInner = c("#3C4029"),
        oculusOuter = c("#5A1121"),
        innerSpandrel = c("#5A1121"),
        outerSpandrel = c("#262418"),
        foil = c("#EAA639") to c("#6E3B52"),
        lune = c("#5A1121"),
        petal = c("#6E3B52"),
        plain = c("#5A1121"),
        stone = c("#D99A3E")
    )

    /** Noir (défunts) : ANTHRACITE dominant, en dialogue avec un GRIS PERLE
     *  clair (étoile de l'anneau intérieur) — le contraste du clair et du
     *  sombre, comme la grisaille ; un écho violet dans les pétales (#3E3248)
     *  et l'oculus (#251A2C). Teintes de LiturgicalPalettes.NOIRE ; nouvelles
     *  teintes #262320, #B4B2AE, #E8E6E1, #3E3248. Première version (oct.
     *  2026), jugée « de la même couleur partout » : anneau intérieur ardoise
     *  #57534C. */
    val NOIRE = RosaceScheme(
        name = "Noire",
        outerField = c("#2E2B28") to c("#262320"),
        innerField = c("#B4B2AE") to c("#A6A6A8"),
        fillet = c("#DCDAD5") to c("#14100E"),
        core = c("#E8E6E1"),
        oculusInner = c("#A6A6A8"),
        oculusOuter = c("#251A2C"),
        innerSpandrel = c("#14100E"),
        outerSpandrel = c("#57534C"),
        foil = c("#E8E6E1") to c("#A6A6A8"),
        lune = c("#14100E"),
        petal = c("#3E3248"),
        plain = c("#14100E")
    )

    /** Bleu marial (dévotionnel) : BLEU dominant, en dialogue avec un IVOIRE
     *  (étoile de l'anneau intérieur) et l'argent des petits écoinçons ; ors
     *  en accents. Teintes de LiturgicalPalettes.MARIAL ; nouvelles teintes
     *  #285188, #5682BA, #EDE6D3 / #E2D9C2 (ivoire) ; #F3F4F2 vient des fonds
     *  RayField. Première version (oct. 2026), jugée monochrome : anneau
     *  intérieur bleu ciel #7FA8D9. */
    val MARIAL = RosaceScheme(
        name = "Marial",
        outerField = c("#2E5C9A") to c("#285188"),
        innerField = c("#EDE6D3") to c("#E2D9C2"),
        fillet = c("#F3F4F2") to c("#D9A441"),
        core = c("#D9A441"),
        oculusInner = c("#D9A441"),
        oculusOuter = c("#1D3461"),
        innerSpandrel = c("#1D3461"),
        outerSpandrel = c("#A9B4BD"),
        foil = c("#D9A441") to c("#F3F4F2"),
        lune = c("#1D3461"),
        petal = c("#5682BA"),
        plain = c("#1D3461")
    )

    /** Pierre et plombs seuls : tout le verre en blanc cassé. */
    val PIERRE_ET_PLOMB = run {
        val w = c("#F7F4EC")
        RosaceScheme(
            name = "Pierre et plomb",
            outerField = w to w, innerField = w to w, fillet = w to w,
            core = w, oculusInner = w, oculusOuter = w, innerSpandrel = w, outerSpandrel = w,
            foil = w to w, lune = w, petal = w, plain = w,
            shadedFields = false
        )
    }

    /** Pierre claire (blanc chaud grisé), plus douce avec les palettes claires ;
     *  la pierre par défaut est #C9C1B2. S'emploie avec copy(stone = …). */
    val PIERRE_CLAIRE: ColorRGBa = c("#E4DED4")

    /** Pierre par défaut (greige), pour revenir à la pierre habituelle. */
    val PIERRE_GREIGE: ColorRGBa = c("#C9C1B2")

    /** Pierre ambre (celle de VERT_CRAMOISI et CRAMOISI_VERT). */
    val PIERRE_AMBRE: ColorRGBa = c("#D99A3E")

    /** Pierre crème, plus chaude que la pierre par défaut (#C9C1B2, un greige). */
    val PIERRE_CREME: ColorRGBa = c("#E6DCCB")

    /** Pierre blanc chaud, la plus claire. */
    val PIERRE_BLANC_CHAUD: ColorRGBa = c("#F0E9DF")

    /** Les sept palettes liturgiques, dans l'ordre de LiturgicalPalettes.ALL. */
    val LITURGICAL = listOf(ORDINAIRE, NOEL, AVENT, ROUGE, NOIRE, ROSE, MARIAL)

    /** Le jeu de couleurs de rosace correspondant à une palette liturgique
     *  (par exemple RosaceSchemes.forLiturgical(liturgicalPalette), pour que
     *  la rosace suive la saison choisie en haut de TemplateProgram.kt). */
    fun forLiturgical(palette: LiturgicalPalette): RosaceScheme = when (palette) {
        LiturgicalPalettes.ORDINAIRE -> ORDINAIRE
        LiturgicalPalettes.NOEL -> NOEL
        LiturgicalPalettes.AVENT -> AVENT
        LiturgicalPalettes.ROUGE -> ROUGE
        LiturgicalPalettes.NOIRE -> NOIRE
        LiturgicalPalettes.ROSE -> ROSE
        LiturgicalPalettes.MARIAL -> MARIAL
        else -> CATHEDRALE
    }
}

// ================================================================ palettes par rôles

/**
 * Palette PAR RÔLES, commune aux nouveaux dessins de rosace (A médiéval
 * sobre ; à venir : B curviligne, C « dalle », C « arcades »). Chaque
 * dessin répartit lui-même ces rôles sur ses pièces : une même palette
 * s'applique ainsi aux quatre dessins. (La rosace rayonnante d'origine
 * garde ses RosaceScheme.)
 *
 * Retenues le 1er nov. 2026 ; leçon des essais : le rose fonctionne quand
 * il PERCE une couleur profonde, avec un centre lumineux (pas de sauge, pas
 * de grisé, pas de fuchsia).
 */
data class RosacePalette(
    val name: String,
    /** Couronne extérieure (deux teintes). */
    val outer: Pair<ColorRGBa, ColorRGBa>,
    /** Étoile, anneau intermédiaire (deux teintes). */
    val middle: Pair<ColorRGBa, ColorRGBa>,
    /** Centre (deux teintes ; la première est l'ivoire du cœur). */
    val centre: Pair<ColorRGBa, ColorRGBa>,
    /** Fonds sombres. */
    val deep: ColorRGBa,
    /** Grandes surfaces sombres, éclaircies d'un cran par rapport à deep. */
    val deepBig: ColorRGBa,
    /** Accent. */
    val accent: ColorRGBa,
    /** Or (trèfles ; points de la couronne du dessin B). */
    val gold: ColorRGBa,
    /** Croix des axes (dessins C seulement : pas de croix dans A et B). */
    val cross: ColorRGBa,
    /** Rose très pâle : anneau autour des centres ivoire (A, B). */
    val veryPale: ColorRGBa = ColorRGBa.fromHex("#F3DFE4"),
    /** Pierre du remplage (A, B). */
    val stone: ColorRGBa = ColorRGBa.fromHex("#D8CDB8"),
    /** Plombs (charbon plutôt que noir) : plombs de structure, contour extérieur. */
    val lead: ColorRGBa = ColorRGBa.fromHex("#343436"),
    /** Plombs fins (« contour décoratif ») des dessins B et C, qui ont une
     *  hiérarchie de plombs ; null = même couleur que lead. Sans effet sur le
     *  dessin A (une seule épaisseur de plomb) ni sur la rosace rayonnante. */
    val leadFine: ColorRGBa? = null,
    /** Texture du verre (GlassStyle.textureStrength) propre à la palette,
     *  appliquée si la recette garde la valeur par défaut ; null = celle de la
     *  recette, comme toutes les palettes antérieures (Noël C2 : 0,13, moitié
     *  de la valeur par défaut, pour des blancs moins nuageux). */
    val glassTexture: Double? = null,
    /** Épaisseur des plombs fins des rosaces (VitrailConfig.fineLeadJointFactor
     *  et fineLeadNervureFactor) propre à la palette, appliquée si la recette ne
     *  les fixe pas ; null = celle du dessin, comme toutes les palettes
     *  antérieures (Noël C2 : 1,2 au lieu de 0,6). */
    val fineLeadFactor: Double? = null,
    /** Rosace C2 seulement : qualificatifs symétriques pour overrides
     *  (Noël C2, étape 10, 30 nov. 2026). Selon l'écart angulaire de la
     *  pièce au bras de croix le plus proche (0 à 45°) : « #axe » (moins de
     *  20°), « #mid » (20 à 40°), « #diag » (40° et plus, axe des pétales) ;
     *  selon son rayon : « #in » (moins de 0,62), « #out ». On cherche
     *  « étiquette#angle », puis « étiquette#rayon », puis l'étiquette seule
     *  (étiquette = ce qui suit « @ », ou le rôle). Respecte la symétrie
     *  d'ordre 8 du dessin. false = comme toutes les palettes antérieures. */
    val symQualifiers: Boolean = false,
    /** Rosace A seulement : qualificatif « #alt » (rose A, étape 5, 3 déc. 2026).
     *  Les pièces dont l'axe tombe dans un secteur de 30° impair (secteurs
     *  centrés sur 0°, 30°, 60°… ; impairs : 30°, 90°, 150°…) cherchent
     *  d'abord « étiquette#alt » dans les overrides : les paires de grandes
     *  lancettes et de lancettes rayonnantes alternent d'un lobe à l'autre,
     *  symétrie d'ordre 6 avec miroirs sur les axes des lobes (verticale et
     *  horizontale comprises). Sans clé « #alt », rien ne change.
     *  false = comme toutes les palettes antérieures. */
    val altQualifiers: Boolean = false,
    /** Rosace A seulement : qualificatifs « #axe » et « #tw » (rose A,
     *  étape 18, 3 déc. 2026), une alternance en tourbillon comme celle des
     *  amandes de B1, inversée de part et d'autre de la verticale et de
     *  l'horizontale (la rosace reste symétrique par rapport à ces deux axes).
     *  Pétales de l'oculus (12, tous les 30°) : ceux qui sont sur la
     *  verticale ou l'horizontale cherchent « oc_lancet#axe » ; les huit
     *  autres alternent entre « oc_lancet#tw » et « oc_lancet », le sens
     *  s'inversant d'un quadrant à l'autre. Lancettes rayonnantes (24, deux
     *  par travée) : contre-change, la lancette d'un côté de sa travée cherche
     *  « sub_lancet.field0#tw » et « sub_lancet.field1#tw », l'autre les
     *  couleurs de base ; même inversion d'un quadrant à l'autre.
     *  false = comme toutes les palettes antérieures. */
    val twistQualifiers: Boolean = false,
    /** Rosace A seulement, avec twistQualifiers (rose A, étape 20, 4 déc.
     *  2026) : les lancettes rayonnantes (24) ne suivent plus le contre-change
     *  mais une croix graduée, selon leur écart angulaire à la verticale ou à
     *  l'horizontale la plus proche : « #axe » (les 8 qui bordent les axes,
     *  écart 5,6°), « #mid » (les 8 suivantes, 24,4°), « #diag » (les 8 qui
     *  bordent les diagonales, 35,6°). Symétrie par rapport aux axes et aux
     *  diagonales. false = comme toutes les palettes antérieures. */
    val crossQualifiers: Boolean = false,
    /** Rosace A seulement (rose A, étape 21, 4 déc. 2026) : dégradé des
     *  lancettes rayonnantes (24), chacune d'une seule teinte, qualificatif
     *  « #gNN » cherché avant tout autre pour sub_lancet.field0 et .field1.
     *  1 = dégradé vertical en miroir (12 crans, NN de 00 en haut à 11 en bas,
     *  symétrique de part et d'autre de la verticale) ; 2 = spirale (24 crans,
     *  NN de 00 à 23 dans le sens des aiguilles d'une montre depuis midi).
     *  Depuis l'étape 22, les grands écoinçons entre les lobes
     *  (spandrel1.outer) suivent aussi le dégradé s'ils ont des clés « #gNN »
     *  (crans impairs, ils sont à 15°, 45°, 75°… de la verticale).
     *  0 = comme toutes les palettes antérieures. */
    val gradLancets: Int = 0,
    /** Qualificatifs de la couronne des grandes lancettes et de la bordure
     *  (dessin A, étape 27 rose, 4 déc. 2026), pour les étiquettes lancet2.*
     *  et spandrel2, dans cet ordre : « #gNN » dégradé vertical en 12 crans
     *  (00 en haut, comme gradLancets 1), « #axe » pièces à moins de 15° d'un
     *  axe (12 h, 3 h, 6 h, 9 h), « #odd » une pièce sur deux (pas de 15°).
     *  false = comme toutes les palettes antérieures. */
    val crownQualifiers: Boolean = false,
    /** Lumière directionnelle (en points, comme lightAmount) des pièces dont
     *  le centre est à plus de 0,58 du centre de la rosace (dessin A : grandes
     *  lancettes et bordure), à la place de lightAmount ; le cœur garde
     *  lightAmount (étape 28 rose, 4 déc. 2026). null = lightAmount partout,
     *  comme toutes les palettes antérieures. */
    val crownLight: Double? = null,
    /** Anneau autour du médaillon (rôle « cen1 », dessin B2) en dégradé
     *  vertical, comme les petites lancettes de la A rose (B2 rose, étape 50,
     *  7 déc. 2026) : chaque pièce prend la teinte de la liste à sa hauteur
     *  (premier élément en haut, dernier en bas, symétrique gauche / droite ;
     *  interpolation OKLab entre deux teintes voisines). Vide = centre.second,
     *  comme toutes les palettes antérieures. */
    val ringGradient: List<ColorRGBa> = emptyList(),
    /** Couleurs imposées à certaines pièces, repérées par une étiquette.
     *  Vide = couleurs des rôles seuls (toutes les palettes antérieures).
     *  Étiquettes disponibles :
     *  - dessin A : "spandrel2" (écoinçons du bord, alternés sinon accent / deepBig) ;
     *  - couronne des dessins B : "ogeeA", "ogeeB" (pièces en accolade),
     *    "middleA", "middleB" (pièces du milieu), "footA", "footB" (pieds) ;
     *    A et B désignent une lancette sur deux ;
     *  - dessin B1 : "almondA", "almondAShade", "almondB" (moitiés des grandes
     *    amandes), "small" (petites amandes) ; dessin B2 : "branchA",
     *    "branchB" (moitiés des branches de l'étoile), "branchAxis" (pièces
     *    entières centrées sur l'axe d'une branche), "branchAxisShade" (les
     *    mêmes, sur une branche tournée à l'opposé de la lumière), "branchRoot"
     *    (petits triangles centrés entre deux branches) ;
     *  - dessin C : "lancet" (lancettes des diagonales) et "panel" (panneaux
     *    des diagonales dans la couronne extérieure), tous deux de rôle acc ;
     *    "armEnd" (extrémités des bras de la croix, au-delà de l'anneau r3) ;
     *    "panelEnd" (bout des panneaux des diagonales, au bord) ;
     *  - dessin A : "lancet2.inner", "lancet2.middle", "lancet2.head" (trois
     *    bandes des grandes lancettes), "sub_lancet.field0" et ".field1"
     *    (panneaux intérieur et extérieur des pétales), "oc_lancet" (couronne
     *    autour de l'oculus), "spandrel1.inner", "spandrel1.outer",
     *    "arch_spandrel", "head_lune", "spandrel2", "h2_core", "head_core",
     *    "oculus.core", "oculus.oc_in", "oculus.oc_out" (voir
     *    RosaceGeometry.medievalTag). */
    val overrides: Map<String, ColorRGBa> = emptyMap(),
    /** Palette du cœur (palette mariale, 16 nov. 2026) : si elle est donnée,
     *  chaque pièce glisse continûment de sa couleur dans cette palette-ci
     *  (bord) à sa couleur dans « inner » (cœur), selon la distance de son
     *  centre de gravité au centre de la rosace : couleur du bord au-delà de
     *  gradientStart, du cœur en deçà de gradientEnd, mélange en OKLab entre
     *  les deux (adouci en « smoothstep » si gradientSmooth). L'or n'est
     *  jamais mélangé. Null pour toutes les autres palettes. */
    val inner: RosacePalette? = null,
    val gradientStart: Double = 0.92,
    val gradientEnd: Double = 0.30,
    val gradientSmooth: Boolean = false,
    /** Lumière directionnelle (palette mariale) : écart de clarté OKLab, en
     *  centièmes (24 = ±0,24 aux bords), selon la position de la pièce par
     *  rapport à la lumière du rendu (haut gauche, GlassStyle.lightDirection) :
     *  plus clair en haut à gauche, plus sombre en bas à droite. Teinte et
     *  saturation inchangées ; l'or n'est jamais éclairé. 0 = aucune. */
    val lightAmount: Double = 0.0,
    /** Relèvement des sombres (palette noire de C2, 23 nov. 2026) : après la
     *  lumière directionnelle, les clartés OKLab sous 0,30 sont resserrées
     *  linéairement pour que 0,10 devienne cette valeur (0,30 et au-delà :
     *  inchangés). L'ordre des pièces et le dégradé sont conservés, en plus
     *  doux ; le plomb, opaque, reste plus sombre que tout le verre. Teinte et
     *  saturation inchangées ; l'or n'est pas concerné. null = aucun. */
    val lightnessFloor: Double? = null,
    /** La croix échappe à la lumière directionnelle (lightAmount) : elle se lit
     *  comme une structure unie sur un fond qui vibre (soleil noir, phase 16).
     *  Le relèvement des sombres s'applique toujours. false = comportement actuel. */
    val unlitCross: Boolean = false,
    /** Pétales en deux matières (dessin C2 ; rouge, 25 nov. 2026) :
     *  transposition du traitement de la C2 noire V1-BC. null = pétales et
     *  flammes de la couleur de leur rôle (toutes les palettes antérieures).
     *  Voir PetalSplit. */
    val petalSplit: PetalSplit? = null,
    /** Lumière directionnelle (en points, comme lightAmount) appliquée aux
     *  flammes (mid0@flame) quand elles sont exactement de l'or de la
     *  palette, qui sinon n'est jamais éclairé (le calice reste plat).
     *  0 = flammes d'or plates, comme toutes les palettes antérieures. */
    val goldFlameLight: Double = 0.0,
    /** Lumière directionnelle supplémentaire (en points, comme lightAmount)
     *  sur les branches de l'étoile du dessin B2 (rôles « …@branch… ») :
     *  dégradé continu sur l'étoile sans toucher au reste de la rosace
     *  (26 nov. 2026). 0 = aucune, comme toutes les palettes antérieures. */
    val starLight: Double = 0.0,
    /** Lumière directionnelle supplémentaire (en points, comme lightAmount)
     *  par rôle de base (« cross », « deepBig »…), appliquée après tout le
     *  reste : sert à modeler une grande surface d'or, que la lumière de la
     *  palette n'atteint jamais (croix ou bordure en or, violet C2, 27 nov.
     *  2026). Vide = aucune, comme toutes les palettes antérieures. */
    val roleLight: Map<String, Double> = emptyMap(),
    /** Couleur des quatre extrémités de la croix logées dans la bordure (dessin
     *  C2, pièces « cross » au-delà du rayon 0,85) : donne une bordure continue
     *  quand la bordure est en or (violet C2, 27 nov. 2026). Reçoit la lumière
     *  roleLight["deepBig"]. null = couleur de la croix, comme toutes les
     *  palettes antérieures. */
    val crossEnds: ColorRGBa? = null,
    /** Lumière directionnelle sur l'or de la palette (pièces dont la couleur
     *  est exactement palette.gold : anneau, calice, pointes, flammes et
     *  accents en or), en points comme lightAmount ; dans l'ombre, la teinte
     *  tourne de goldShadowHue degrés × la part d'ombre (négatif = plus chaud,
     *  vers le miel). 0 = or jamais éclairé, comme toutes les palettes
     *  antérieures (violet C2, étape 11, 27 nov. 2026). */
    val goldLight: Double = 0.0,
    val goldShadowHue: Double = 0.0,
    /** Teinte qui dépend de la clarté finale de chaque pièce de verre (hors or
     *  et hostie) : voir HueRamp. null = aucune, comme toutes les palettes
     *  antérieures. */
    val hueRamp: HueRamp? = null,
    /** Écart de clarté propre à chaque pièce de verre (hors or et hostie), en
     *  points, ± pieceVariation : comme des plaques de verre jamais tout à fait
     *  identiques. Déterministe (position de la pièce), ne consomme aucun
     *  tirage aléatoire. 0 = aucun, comme toutes les palettes antérieures. */
    val pieceVariation: Double = 0.0,
    /** Écart de saturation propre à chaque pièce de verre, en fraction
     *  (0,15 = ± 15 %), même principe que pieceVariation. 0 = aucun. */
    val pieceChromaVariation: Double = 0.0,
    /** Direction de la lumière directionnelle (voir rosaceDirectionalLight) :
     *  0,35 = réglage historique (surtout du haut), 1,0 = diagonale depuis le
     *  haut à gauche (violet C2, étape 13, 27 nov. 2026). */
    val lightSkew: Double = 0.35,
    /** Part de l'assombrissement gardée du côté de l'ombre par toutes les
     *  lumières directionnelles de la palette (lightAmount, flowerLight,
     *  roleLight, goldLight…) : 1,0 = lumière symétrique, comme toutes les
     *  palettes antérieures ; 0,0 = le haut s'éclaircit, le bas ne s'assombrit
     *  pas (violet C2, étape 18, 29 nov. 2026). */
    val lightShadow: Double = 1.0,
    /** Points de clarté OKLab ajoutés, à teinte et saturation (a, b)
     *  inchangées, à toutes les pièces de verre de couleur, sauf la croix et la
     *  bordure (et jamais à l'or ni à l'hostie) ; appliqué après la lumière et
     *  le verre vivant, donc les écarts de clarté entre pièces sont conservés.
     *  0 = aucun, comme toutes les palettes antérieures (violet C2, étape 19,
     *  29 nov. 2026). */
    val glassLift: Double = 0.0,
    /** Si non null : remplace glassLift pour les pièces du fond (out0, out1),
     *  en points (négatif = fond plus sombre). null = glassLift partout, comme
     *  toutes les palettes antérieures (violet C2, étape 22, 29 nov. 2026). */
    val fieldLift: Double? = null,
    /** false : la bordure (deepBig) ne reçoit pas le verre vivant et reste
     *  uniforme ; elle garde la lumière directionnelle (violet C2, étape 22). */
    val varyBorder: Boolean = true,
    /** true : la bordure (deepBig ; dessin A : spandrel2) ne reçoit pas la
     *  lumière directionnelle (lightAmount) et reste d'une seule clarté ; les
     *  accents d'or ne changent pas. false = comme toutes les palettes
     *  antérieures (violet C2, étape 23, 29 nov. 2026 ; dessin A : violet A,
     *  30 nov.). goldLight agit aussi sur le dessin A depuis le 30 nov. (pièces
     *  d'or reconnues à leur teinte, voir estOr). */
    val unlitBorder: Boolean = false,
    /** Écart de clarté (± points) entre les pièces d'un même pétale, le même
     *  pour les quatre pétales (la pièce correspondante de chaque pétale reçoit
     *  le même écart : clé = position repliée dans un quart). 0 = aucun, comme
     *  toutes les palettes antérieures (violet C2, étape 24, 29 nov. 2026). */
    val petalPieceVariation: Double = 0.0,
    /** Écart de clarté (± points) en damier dans chaque pétale : la pièce
     *  intérieure d'un côté de l'axe et la pièce extérieure de l'autre côté
     *  s'éclaircissent, les deux autres s'assombrissent d'autant ; la clarté
     *  moyenne du pétale ne change pas et aucune direction de lumière ne se
     *  dégage. 0 = aucun, comme toutes les palettes antérieures (violet C2,
     *  étape 25, 29 nov. 2026). */
    val petalChecker: Double = 0.0,
    /** true : le damier est inversé dans deux pétales opposés (haut droit et
     *  bas gauche) ; false : même damier (en miroir) dans les quatre. */
    val petalCheckerAlternate: Boolean = false,
    /** Rôles de base (avant « @ ») ou étiquettes (après « @ », sans « # »)
     *  exclus du verre vivant (pieceVariation, pieceChromaVariation) : ex.
     *  « cen0 », « almondA ». Vide = aucune exclusion. */
    val fixedTags: Set<String> = emptySet(),
    /** Écart de clarté du verre vivant propre à certaines étiquettes (après
     *  « @ », sans « # »), à la place de pieceVariation : ex. « footA » to
     *  12.0. Vide = pieceVariation partout (violet B2, étape 6, 29 nov. 2026). */
    val pieceVariationByTag: Map<String, Double> = emptyMap(),
    /** false : la croix ne reçoit pas le verre vivant (pieceVariation,
     *  pieceChromaVariation) et reste un seul verre (violet C2, étape 16). */
    val varyCross: Boolean = true,
    /** Si non null : écart de clarté propre à chaque PÉTALE (± points, le
     *  même pour toutes ses pièces) au lieu de pieceVariation, plus un écart
     *  minime entre ses pièces (15 % de cette valeur) ; la saturation des
     *  pétales varie aussi par pétale (moitié de pieceChromaVariation). */
    val petalVariation: Double? = null,
    /** Biseau métallique des branches de l'étoile du dessin B2 (rôles
     *  « …@branchAxis » et « …@branchAxisShade ») : un reflet à l'intérieur
     *  de chaque branche (26 nov. 2026), voir StarBevel. null = aucun, comme
     *  toutes les palettes antérieures (shader inchangé). */
    val starBevel: StarBevel? = null,
    /** Lumière directionnelle propre à la fleur du dessin C2 (pétales
     *  « mid1@petal » et flammes « mid0@flame ») ; null = celle de la
     *  palette (lightAmount), comme toutes les palettes antérieures. */
    val flowerLight: Double? = null
) {
    /** Couleur d'un rôle, tel que les dessins B et C le notent sur leurs
     *  pièces (RosaceStyles.kt) : out0, out1, mid0, mid1, cen0, cen1, deep,
     *  deepBig, acc, gold, cross, veryPale. Un rôle peut porter une étiquette
     *  (« acc@ogeeB ») : la couleur de overrides[étiquette] l'emporte alors,
     *  si la palette en définit une ; sinon, celle du rôle. */
    fun colorOfRole(role: String): ColorRGBa {
        val at = role.indexOf('@')
        if (at < 0) return colorOfBaseRole(role)
        return overrideOf(role.substring(at + 1)) ?: colorOfBaseRole(role.substring(0, at))
    }

    /** Couleur imposée à une étiquette. Une étiquette peut porter des
     *  qualificatifs après « # » (« almondA#axis », « lancet2.head#lit ») :
     *  on cherche l'étiquette complète, puis sans son dernier qualificatif, et
     *  ainsi de suite. Les palettes sans clé « …#… » ne voient donc aucune
     *  différence. */
    fun overrideOf(tag: String): ColorRGBa? {
        var t = tag
        while (true) {
            overrides[t]?.let { return it }
            val h = t.lastIndexOf('#')
            if (h < 0) return null
            t = t.substring(0, h)
        }
    }

    private fun colorOfBaseRole(role: String): ColorRGBa = when (role) {
        "out0" -> outer.first
        "out1" -> outer.second
        "mid0" -> middle.first
        "mid1" -> middle.second
        "cen0" -> centre.first
        "cen1" -> centre.second
        "deep" -> deep
        "deepBig" -> deepBig
        "acc" -> accent
        "gold" -> gold
        "cross" -> cross
        "veryPale" -> veryPale
        else -> deep
    }
}

object RosacePalettes {
    private fun c(hex: String) = ColorRGBa.fromHex(hex)

    /** Rose, grenat et or — VALIDÉE pour Gaudete et Laetare (2 nov. 2026),
     *  palette de référence des rosaces A, B, C. */
    val GRENAT_OR = RosacePalette(
        name = "Rose, grenat et or",
        outer = c("#6E2238") to c("#7E2C44"),
        middle = c("#C9879C") to c("#DDA7B6"),
        centre = c("#F5E6DA") to c("#E9C3CB"),
        deep = c("#3E1222"),
        deepBig = c("#561A2D"),
        accent = c("#9A4A5E"),
        gold = c("#C9A55A"),
        cross = c("#F5E6DA"),
        lead = c("#343436")
    )

    // MARIALE (bleu marial, dévotionnel : hommage à Marie, « couronnée
    // d'étoiles », Ap 12, 1) — « Majesté et lumière », VALIDÉE le 17 nov. 2026
    // pour A, B1 et B2 (briefs de l'autre IA, 14-17 nov.) : outremer au bord,
    // céruléen au cœur, glissement linéaire. Écartée : « demi-teintes
    // adoucies » (écart jugé à peine perceptible dans OpenRNDR). Lumière
    // directionnelle ±24 (OKLab, clarté seule ; peut-être à réduire), or
    // #DDB96A jamais éclairé, pierre et plombs de marialBase. Répartition :
    //  - A : couronne d'oculus et pétales intérieurs en bleu clair, pétales
    //    extérieurs et bas des grandes lancettes en bleu moyen, milieu en
    //    accent, têtes en outremer ; 12 cœurs et 24 trèfles dorés ; pour
    //    MARIAL_MAJESTE_A, couronne extérieure unie #2D4A9F (17 nov.) ;
    //  - B1 (« B1-A ») : grandes amandes bicolores (nacre / bleu moyen), unies
    //    de part et d'autre de chaque axe, contour bleu clair, 12 petites
    //    amandes dorées (les douze étoiles), médaillon nacré ;
    //  - B2 : branches de l'étoile bleu clair, rubans nacrés continus jusqu'à
    //    la pierre (petits triangles des croisements compris).
    // Ordre des 11 teintes : couronne, couronne 2, anneau, anneau clair,
    // centre, nacre, fonds, grands fonds, accent, or, très pâle.
    private val marialMajesteBord = listOf("#1D3088", "#2742A0", "#7AA4DA", "#ABC6EB", "#FBFBFC", "#E3EBF6", "#13205E", "#1A2C78", "#3757B2", "#DDB96A", "#EDF1F9")
    private val marialMajesteCoeur = listOf("#24548F", "#2E63A4", "#8DB7DF", "#BCD5EE", "#FCFBF8", "#E8EFF6", "#1A3B70", "#22498A", "#4C82C0", "#DDB96A", "#F1F4F8")

    /** Couronne extérieure de A d'une seule teinte (têtes des grandes lancettes
     *  et pointes du bord, 48 pièces ; trèfles dorés inchangés) : outremer
     *  #2D4A9F, retenu le 17 nov. 2026 pour MARIAL_MAJESTE_A. La même teinte au
     *  bord et au cœur, pour que le glissement ne la nuance pas : seule la
     *  lumière directionnelle la module. Supprime l'alternance des pointes. */
    private val marialCouronneA = "#2D4A9F"

    /** Base commune des palettes mariales (reprise d'Arctic Night, palette
     *  d'essai retirée le 17 nov. 2026) : seules la pierre #D9DAD6 et les plombs
     *  #262B33 servent telles quelles dans les palettes Majesté ;
     *  MARIAL_C en garde en outre les fonds #0D1B2A, l'accent #3F6699, l'or
     *  #D9BE7A et le très pâle #E8F1F8. */
    private val marialBase = RosacePalette(
        name = "Bleu marial (base)",
        outer = c("#1B2B5E") to c("#24396F"),
        middle = c("#7DB0D3") to c("#A8CDE5"),
        centre = c("#F8FAFC") to c("#DCEBF5"),
        deep = c("#0D1B2A"),
        deepBig = c("#16294A"),
        accent = c("#3F6699"),
        gold = c("#D9BE7A"),
        cross = c("#F8FAFC"),
        veryPale = c("#E8F1F8"),
        stone = c("#D9DAD6"),
        lead = c("#262B33")
    )

    private fun marial(name: String, k: List<String>, design: String, crown: String? = null): RosacePalette {
        val base = marialBase.copy(name = name,
            outer = c(k[0]) to c(k[1]), middle = c(k[2]) to c(k[3]), centre = c(k[4]) to c(k[5]),
            deep = c(k[6]), deepBig = c(k[7]), accent = c(k[8]), gold = c(k[9]), cross = c(k[4]), veryPale = c(k[10]))
        return when (design) {
            "A" -> base.copy(overrides = mapOf(
                "oc_lancet" to c(k[3]), "sub_lancet.field0" to c(k[3]), "sub_lancet.field1" to c(k[2]),
                "lancet2.inner" to c(k[2]), "lancet2.middle" to c(crown ?: k[8]), "lancet2.head" to c(crown ?: k[0]))
                    + (if (crown != null) mapOf("spandrel2" to c(crown)) else emptyMap()))
            "B1" -> base.copy(middle = c(k[3]) to c(k[3]), centre = c(k[5]) to c(k[5]), overrides = mapOf(
                "almondA" to c(k[5]), "almondAShade" to c(k[5]), "almondB" to c(k[2]),
                "almondA#axis" to c(k[2]), "almondAShade#axis" to c(k[2]), "almondB#axis" to c(k[5]),
                "small" to c(k[9]), "footA" to c(k[2]), "middleB" to c(k[2])))
            else -> base.copy(middle = c(k[2]) to c(k[5]), overrides = mapOf(
                "branchA" to c(k[3]), "branchB" to c(k[3]), "branchAxis" to c(k[3]), "branchAxisShade" to c(k[3]),
                "branchRoot" to c(k[5]), "footB" to c(k[3])))
        }
    }
    private fun marialPair(name: String, bord: List<String>, coeur: List<String>, design: String, start: Double, end: Double, smooth: Boolean,
                           crown: String? = null) =
        marial(name, bord, design, crown).copy(inner = marial("$name (cœur)", coeur, design, crown),
            gradientStart = start, gradientEnd = end, gradientSmooth = smooth, lightAmount = 24.0)

    val MARIAL_MAJESTE_A = marialPair("Bleu marial, majesté et lumière — A", marialMajesteBord, marialMajesteCoeur, "A", 0.92, 0.30, false, marialCouronneA)
    val MARIAL_MAJESTE_B1 = marialPair("Bleu marial, majesté et lumière — B1", marialMajesteBord, marialMajesteCoeur, "B1", 0.92, 0.30, false)
    val MARIAL_MAJESTE_B2 = marialPair("Bleu marial, majesté et lumière — B2", marialMajesteBord, marialMajesteCoeur, "B2", 0.92, 0.30, false)

    /** Bleu marial, C (À VALIDER) : croix bleu profond lumineux #24449E sur une rosace de
     *  bleus clairs, or qui rayonne de la croix (disque doré, « P4 »), cœur
     *  blanc, bord bleu moyen #4A78B8 ; sans lumière directionnelle. */
    val MARIAL_C = marialBase.copy(name = "Bleu marial — C",
        outer = c("#A8CDE5") to c("#A8CDE5"), middle = c("#DCEBF5") to c("#A8CDE5"),
        centre = c("#F8FAFC") to c("#D9BE7A"), deepBig = c("#4A78B8"), cross = c("#24449E"),
        overrides = mapOf("armEnd" to c("#24449E"), "diagonal" to c("#7DB0D3"), "panelEnd" to c("#DCEBF5"),
            "lancet" to c("#7DB0D3"), "panel" to c("#A8CDE5")))

    /** Rosace C2 « Croix fleurie » (dessin CrossFlowerRosaceCompositionSystem,
     *  briefs du 17 nov. 2026) : PROVISOIRE, pour juger le dessin ; aucun
     *  arbitrage de couleur. Couleurs de MARIAL_C, plus trois étiquettes du
     *  dessin : bande des pétales #7AA4DA et flamme #BCD5EE (teintes de la
     *  palette mariale) ; fond extérieur #8EBCDA (mélange OKLab à 60 % de
     *  #A8CDE5 vers #7DB0D3, « profondeur discrète vers le bord »).
     *  Lumière directionnelle 20 ; l'or n'est pas éclairé. Disque central
     *  (« host ») : ivoire chaud #F2E8CE, celui de la lecture « hostie » de
     *  la croix rayonnante (LiturgicalPalettes.CROSS_ARM_SHADES) ; au centre
     *  de la rosace, la lumière directionnelle ne le modifie pas. */
    val MARIAL_C2 = MARIAL_C.copy(name = "Bleu marial — C2 Croix fleurie (provisoire)", lightAmount = 20.0,
        // Or (anneau, triangles du calice, pointes) : or soutenu de la C2
        // verte (25 nov. 2026), au lieu de l'or pâle #D9BE7A de MARIAL_C.
        // Même couleur pour centre.second et gold : jamais éclairé.
        centre = MARIAL_C.centre.first to c(OR_SOUTENU), gold = c(OR_SOUTENU),
        overrides = MARIAL_C.overrides + mapOf("petal" to c("#7AA4DA"), "flame" to c("#BCD5EE"), "fieldOuter" to c("#8EBCDA"),
            "host" to c("#F2E8CE")))

    // PALETTES « ESTHÉTIQUES » (1er nov. 2026 ; Arctic Night
    // retirée le 17 nov.), ajustées à partir de bases
    // proposées par Laetitia : centre lumineux, pas de teinte grisée,
    // saturation modérée ; pierre et plombs choisis pour chaque palette.

    /** Emerald Depths — verts de vitrail et or ; candidate pour revisiter la
     *  palette verte. Centre et croix en jade pâle, moins blancs que la
     *  première version (#F2F6EE ; croix #F2F6EE), jugés trop blancs dans B et
     *  les C. Base : forêt #0C3B2E, dégradé #D4E8DC → #8FC9A8 → #50997A → #2D5F4D. */
    val EMERALD_DEPTHS = RosacePalette(
        name = "Emerald Depths",
        outer = c("#1D5641") to c("#25654D"),
        middle = c("#5BA27F") to c("#8BC2A3"),
        centre = c("#D9EADD") to c("#B5D6C0"),
        deep = c("#0B3326"),
        deepBig = c("#134434"),
        accent = c("#3A8063"),
        gold = c("#D4AE55"),
        cross = c("#CDE5D4"),
        veryPale = c("#CBE3D3"),
        stone = c("#D8CFBD"),
        lead = c("#28302C")
    )

    /** Ocean Reverie — sarcelle et vert d'eau, sans seconde couleur (la
     *  version avec un accent cuivre a été écartée : plus belle sans). Teintes
     *  de la base telles que données (#14363C ; #CFE6E4 → #7FA8A6 → #335C5A),
     *  la quatrième obtenue par mélange. */
    val OCEAN_REVERIE = RosacePalette(
        name = "Ocean Reverie",
        outer = c("#335C5A") to c("#3E6765"),
        middle = c("#7FA8A6") to c("#9FC1BF"),
        centre = c("#CFE6E4") to c("#A7C7C5"),
        deep = c("#14363C"),
        deepBig = c("#1F4346"),
        accent = c("#598280"),
        gold = c("#BBD6D4"),
        cross = c("#CFE6E4"),
        veryPale = c("#B7D3D1")
    )

    /** Sunset Reverie — bordeaux, corail et or, centre crème pêche ; pierre
     *  grès chaud. Base (fond crème #FBE4C9, dégradé #F4C430 → #FFDAB9 →
     *  #CD5C5C → #800020) réinterprétée : la crème au centre, le bordeaux dans
     *  les fonds ; teintes adoucies. */
    val SUNSET_REVERIE = RosacePalette(
        name = "Sunset Reverie",
        outer = c("#7A1E2E") to c("#8C2A38"),
        middle = c("#D27866") to c("#E7A68E"),
        centre = c("#FCEEDD") to c("#F6D5B8"),
        deep = c("#4A1420"),
        deepBig = c("#64192A"),
        accent = c("#B04A45"),
        gold = c("#E2B04A"),
        cross = c("#FCEEDD"),
        veryPale = c("#F9E3CF"),
        stone = c("#E2D3BB"),
        lead = c("#33292A")
    )

    /** Orchid Shadow — prune presque noire et orchidée, or ancien. À L'ESSAI :
     *  à comparer avec la palette violette actuelle avant de décider. Base :
     *  #1A0F1C, dégradé #C8A5C4 → #9B7498 → #6B4A6B → #3D2540, désgrisé. */
    val ORCHID_SHADOW = RosacePalette(
        name = "Orchid Shadow",
        outer = c("#46264C") to c("#55305C"),
        middle = c("#A86FA6") to c("#C899C4"),
        centre = c("#F6EDF3") to c("#E6CDE1"),
        deep = c("#1C1020"),
        deepBig = c("#2D1A33"),
        accent = c("#7A4680"),
        gold = c("#C9A55A"),
        cross = c("#F6EDF3"),
        veryPale = c("#EFE0EB"),
        stone = c("#D6CCC4"),
        lead = c("#2A2229")
    )

    // PALETTES LITURGIQUES DES ROSACES A, B, C (2 nov. 2026), d'après les
    // teintes indicatives proposées par l'autre IA, adaptées. Vert : validée.
    // Blanc : à l'essai (v2a, v2b) — et C demandera une palette blanche propre,
    // sa croix ne ressortant que sur un fond soutenu.

    /** Vert, ivoire et or — validée le 2 nov. 2026, REMPLACÉE le 9 nov. 2026
     *  par VERT_A, VERT_B1, VERT_B2 et VERT_C (une palette par dessin) ;
     *  conservée pour mémoire, n'est plus proposée dans TemplateProgram.kt.
     *  Version 2 : plus de profondeur et de
     *  nuances, sans dominante sauge ni émeraude. Teintes indicatives #174C3B,
     *  #287653, #559875, #A5C8AD, ivoire #F1EBDD, or ancien #B69550 ; le vert
     *  clair #A5C8AD (proche de la sauge) n'est pas employé tel quel : il est
     *  remplacé par #8DBB9C (rôle middle) et #CFE0CC (anneaux clairs) ; l'or
     *  est éclairci (#BE9C52), un or trop sombre virant au bronze sous le verre.
     *  Version 1 (#2F6B45, #3C7A4E, #6FA77E…), jugée trop uniforme. */
    val VERT_IVOIRE_OR = RosacePalette(
        name = "Vert, ivoire et or",
        outer = c("#174C3B") to c("#1F5E46"),
        middle = c("#559875") to c("#8DBB9C"),
        centre = c("#F1EBDD") to c("#CFE0CC"),
        deep = c("#123D30"),
        deepBig = c("#1B5240"),
        accent = c("#287653"),
        gold = c("#BE9C52"),
        cross = c("#F1EBDD"),
        veryPale = c("#E6ECDD"),
        lead = c("#2A2E2B")
    )

    /** Cathédrale — VALIDÉE le 3 nov. 2026 pour A, B1 et B2 : les teintes
     *  de RosaceSchemes.CATHEDRALE (rosace rayonnante), réparties sur les rôles.
     *  Couronne extérieure bleue, anneau intermédiaire rouge, trèfles et perles
     *  or, médaillons ivoire et or ; fonds bleu sombre, fond central des B
     *  d'un bleu plus clair. Pierre #C9C1B2 (celle de la rayonnante), plombs
     *  charbon. Pour C : CATHEDRALE_C. */
    val CATHEDRALE = RosacePalette(
        name = "Cathédrale",
        outer = c("#1E3F8F") to c("#24499C"),
        middle = c("#A3162A") to c("#8E1424"),
        centre = c("#E3B23C") to c("#A3162A"),
        deep = c("#1E3F8F"),
        deepBig = c("#1A2F6B"),
        accent = c("#2E5AAE"),
        gold = c("#E3B23C"),
        cross = c("#E9E2C8"),
        veryPale = c("#E9E2C8"),
        stone = c("#C9C1B2"),
        lead = c("#343436"),
        leadFine = c("#343436")
    )

    /** Cathédrale pour C : croix en or. En ivoire, une croix blanche sur du
     *  bleu et du rouge évoquait un drapeau (écartée le 3 nov. 2026). */
    val CATHEDRALE_C = CATHEDRALE.copy(
        name = "Cathédrale — C",
        cross = c("#E3B23C")
    )

    // ROUGE (Passion, Pentecôte, apôtres, martyrs) — « feu au centre », VALIDÉE
    // le 4 nov. 2026 (versions A2-a, B1-a, B2-a, C-a ; cinq itérations d'après
    // les briefs de l'autre IA). Une seule famille, une répartition par
    // dessin. Nuancier (11 teintes) : grenat #5C1220, carmin #7A1528, rubis
    // foncé #911820, rubis #A61B22, écarlate #C62A2A, écarlate clair #D0312D,
    // ambre #E39A35, ambre cuivré #C47A2C, or chaud #D9A441, or clair #E8BE5A,
    // ivoire chaud #F7E3B0 ; plus l'ivoire #F3EBDC du cœur de C (moins jaune).
    // Pierre #D2C6B2, plombs #2E2A2A. Aucune couleur d'écrin froide.
    private val rougeBase = RosacePalette(
        name = "Rouge, feu au centre",
        outer = c("#911820") to c("#A61B22"),
        middle = c("#C62A2A") to c("#7A1528"),
        centre = c("#F7E3B0") to c("#D9A441"),
        deep = c("#5C1220"),
        deepBig = c("#5C1220"),
        accent = c("#A61B22"),
        gold = c("#E8BE5A"),
        cross = c("#E39A35"),
        veryPale = c("#F7E3B0"),
        stone = c("#D2C6B2"),
        lead = c("#2E2A2A"),
        leadFine = c("#2E2A2A")
    )
    private val rougeRingB = mapOf("ogeeA" to c("#911820"), "ogeeB" to c("#911820"), "middleA" to c("#A61B22"),
        "middleB" to c("#A61B22"), "footA" to c("#D0312D"), "footB" to c("#D0312D"))

    /** Rouge, A (A2-a) : lancettes en dégradé (rubis vers le centre, carmin
     *  aux têtes), pétales écarlate puis rubis, couronne autour de l'oculus en
     *  ambre cuivré, oculus ivoire, ambre et or clair ; trèfles or clair. */
    val ROUGE_A_4NOV = rougeBase.copy(
        name = "Rouge, feu au centre — A",
        centre = c("#F7E3B0") to c("#E39A35"),
        deep = c("#7A1528"),
        veryPale = c("#E8BE5A"),
        overrides = mapOf(
            "lancet2.inner" to c("#A61B22"), "lancet2.middle" to c("#911820"), "lancet2.head" to c("#7A1528"),
            "sub_lancet.field0" to c("#C62A2A"), "sub_lancet.field1" to c("#A61B22"), "oc_lancet" to c("#C47A2C"),
            "spandrel1.inner" to c("#7A1528"), "spandrel1.outer" to c("#5C1220"), "arch_spandrel" to c("#5C1220"),
            "head_lune" to c("#7A1528"), "spandrel2" to c("#5C1220"))
    )

    /** Rouge, B1 (B1-a) : moitiés d'amandes ambre et carmin, les amandes
     *  tournées vers l'ombre en ambre cuivré ; contour or chaud, fond rubis,
     *  médaillon ivoire et or clair. */
    val ROUGE_B1_4NOV = rougeBase.copy(
        name = "Rouge, feu au centre — B1",
        middle = c("#D9A441") to c("#7A1528"),
        centre = c("#E8BE5A") to c("#D9A441"),
        overrides = rougeRingB + mapOf(
            "almondA" to c("#E39A35"), "almondAShade" to c("#C47A2C"), "almondB" to c("#7A1528"), "small" to c("#7A1528"))
    )

    /** Rouge, B2 (B2-a) : moitiés des branches de l'étoile en ambre et ambre
     *  cuivré, rubans grenat, fond rubis, anneau du médaillon carmin (l'or ne
     *  touche pas l'ambre), médaillon ivoire et or clair. */
    val ROUGE_B2_4NOV = rougeBase.copy(
        name = "Rouge, feu au centre — B2",
        middle = c("#E39A35") to c("#5C1220"),
        centre = c("#F7E3B0") to c("#7A1528"),
        overrides = rougeRingB + mapOf("branchA" to c("#E39A35"), "branchB" to c("#C47A2C"), "branchAxis" to c("#C47A2C"), "branchAxisShade" to c("#C47A2C"), "branchRoot" to c("#E39A35"))
    )

    /** Rouges A, B1, B2 — « éclat », VALIDÉS le 26 nov. 2026. Vues à côté de
     *  la C2 rouge, les versions du 4 nov. (ROUGE_A_4NOV, _B1_4NOV, _B2_4NOV)
     *  avaient un or et des ambres ternes, et aucune lumière directionnelle.
     *  Les rouges ne changent pas. Pour les trois :
     *  - lightAmount 10 (comme ROUGE_C2) ;
     *  - métaux : or clair #E8BE5A → or soutenu #E7B64A (OR_SOUTENU), or chaud
     *    #D9A441 (0,75 / 0,130 / 80°) → #DBA325 (0,75 / 0,145 / 82°) ;
     *  - ambres : ambre #E39A35 → #EF9F25 (0,765 / 0,155 / 71°), ambre cuivré
     *    #C47A2C (0,645, brun) → #D3801B (0,675 / 0,145 / 64°).
     *  B2 en plus : étoile d'une seule couleur, ambre #EF9F25, avec 10 points
     *  de lumière supplémentaires sur l'étoile seule (starLight ; 20 au total),
     *  d'où un dégradé continu de l'ambre doré (haut gauche) à l'ambre plein.
     *  Défaut corrigé : dans la géométrie Kotlin, chaque branche de l'étoile
     *  est une pièce entière (« branchAxis » vers la lumière,
     *  « branchAxisShade » vers l'ombre) ; les moitiés « branchA » et
     *  « branchB » du 4 nov. n'y existent presque pas : l'étoile de
     *  ROUGE_B2_4NOV était donc tout en ambre cuivré.
     *  Les familles dérivées (violet, vert, noir bleuté, Noël) restent
     *  construites sur les versions du 4 nov. : elles ne changent pas. */
    private val eclatMetauxAmbres = mapOf("#E8BE5A" to OR_SOUTENU, "#D9A441" to "#DBA325",
        "#E39A35" to "#EF9F25", "#C47A2C" to "#D3801B")
    val ROUGE_A = remplacer(ROUGE_A_4NOV.copy(name = "Rouge, feu au centre — A", lightAmount = 10.0), eclatMetauxAmbres)
    val ROUGE_B1 = remplacer(ROUGE_B1_4NOV.copy(name = "Rouge, feu au centre — B1", lightAmount = 10.0), eclatMetauxAmbres)
    val ROUGE_B2 = remplacer(ROUGE_B2_4NOV.copy(name = "Rouge, feu au centre — B2", lightAmount = 10.0), eclatMetauxAmbres).let { p ->
        p.copy(starLight = 10.0, overrides = p.overrides + listOf("branchA", "branchB", "branchAxis", "branchAxisShade", "branchRoot")
            .associateWith { c("#EF9F25") })
    }

    /** Rouge, C (C-a) : croix continue en ambre (extrémités comprises), cœur
     *  ivoire #F3EBDC (évocation discrète de l'hostie : les deux plombs fins
     *  y dessinent une croix), disque et abords de la croix en rouge profond,
     *  lancettes des diagonales écarlate, panneaux du bord en ambre cuivré. */
    val ROUGE_C = rougeBase.copy(
        name = "Rouge, feu au centre — C",
        outer = c("#A61B22") to c("#911820"),
        middle = c("#7A1528") to c("#7A1528"),
        centre = c("#F3EBDC") to c("#5C1220"),
        overrides = mapOf("armEnd" to c("#E39A35"), "panelEnd" to c("#C47A2C"), "lancet" to c("#C62A2A"), "panel" to c("#C47A2C"))
    )

    /** Rouge, C2 « Croix fleurie » — VALIDÉE le 25 nov. 2026 (rubis ; huit
     *  étapes, briefs de l'autre IA ; remplace la R3 provisoire du 18 nov.).
     *  Une seule palette rouge pour la Passion, les martyrs et la Pentecôte.
     *  - croix #4C0611 et bordure #6C071A : grenat-rubis à la teinte du fond
     *    (20°), croix non éclairée (unlitCross) ;
     *  - fond extérieur #890120, fond intérieur assombri #8E0122 (0,42) ;
     *  - pétales rubis #C12538 (0,53 / 0,19 / 21°) ; plus clairs, ils virent
     *    au corail ou au fluo ;
     *  - flammes dans l'or soutenu du calice #E7B64A (étoile d'or continue),
     *    légèrement modelées (goldFlameLight 6) ;
     *  - plomb #1C1818 (0,21), sous le verre le plus sombre : le plomb
     *    habituel (0,29) paraissait plus clair que la croix dans l'ombre ;
     *  - lumière 10. Rôles du dessin : voir c2Palette.
     *  Définie par c2Palette (déclarée plus bas : une fonction, appelable ici ;
     *  MARIAL_C2, dont elle dépend, est initialisée plus haut). */
    val ROUGE_C2: RosacePalette by lazy {
        c2Palette("Rouge rubis — C2 Croix fleurie", "#4C0611", "#6C071A", "#890120", "#8E0122", "#C12538", OR_SOUTENU,
            lead = "#1C1818", light = 10.0, gold = OR_SOUTENU).copy(unlitCross = true, goldFlameLight = 6.0)
    }

    // VIOLET (Avent, Carême) — VALIDÉE le 6 nov. 2026 (direction « V4 indigo »,
    // sept itérations d'après les briefs de l'autre IA ; finition « argent
    // contrasté »). Même répartition que la famille rouge, dessin par dessin :
    // chaque teinte du rouge est remplacée terme à terme par son équivalent
    // violet-indigo (famille froide, teintes 248–258°, aucune dérive rose,
    // rouge ou grenat). Le métal est de l'argent contrasté, commun à A, B1 et
    // B2 ; C n'a pas de métal. Pierre et plombs : ceux du rouge.
    /** Teintes de la famille rouge, dans l'ordre où les familles dérivées
     *  (violet, noir) les remplacent terme à terme : grenat, carmin, rubis
     *  foncé, rubis, écarlate, écarlate clair, ambre, ambre cuivré, or chaud,
     *  or clair, ivoire chaud, ivoire du cœur de C. */
    private val teintesRouges = listOf("#5C1220", "#7A1528", "#911820", "#A61B22", "#C62A2A", "#D0312D",
        "#E39A35", "#C47A2C", "#D9A441", "#E8BE5A", "#F7E3B0", "#F3EBDC").map { c(it) }

    /** Famille dérivée de la répartition rouge : chaque teinte rouge est
     *  remplacée par la teinte de même rang dans cibles (12 teintes) ; la
     *  pierre peut changer, les plombs restent ceux du rouge. */
    private fun depuisRouge(p: RosacePalette, name: String, cibles: List<String>, stone: ColorRGBa? = null): RosacePalette {
        require(cibles.size == teintesRouges.size)
        val vers = cibles.map { c(it) }
        fun m(x: ColorRGBa): ColorRGBa {
            val k = teintesRouges.indexOfFirst { abs(it.r - x.r) < 1e-4 && abs(it.g - x.g) < 1e-4 && abs(it.b - x.b) < 1e-4 }
            return if (k >= 0) vers[k] else x
        }
        return p.copy(
            name = name,
            outer = m(p.outer.first) to m(p.outer.second),
            middle = m(p.middle.first) to m(p.middle.second),
            centre = m(p.centre.first) to m(p.centre.second),
            deep = m(p.deep), deepBig = m(p.deepBig), accent = m(p.accent), gold = m(p.gold),
            cross = m(p.cross), veryPale = m(p.veryPale),
            stone = stone ?: p.stone,
            overrides = p.overrides.mapValues { (_, v) -> m(v) }
        )
    }

    /** Violet : nuit indigo, indigo profond, indigo sombre, indigo violacé,
     *  indigo moyen, indigo clair, lilas lumineux, lilas moyen, argent
     *  contrasté (base, reflet), ivoire froid, ivoire froid du cœur de C. */
    private val violets = listOf("#1B1733", "#2A2350", "#33295E", "#3F3270", "#574A8E", "#7D6FB0",
        "#C9BDE6", "#9C8FC8", "#83868E", "#CDCED2", "#EEEAF6", "#F2F0F7")
    private fun violetOf(p: RosacePalette, name: String) = depuisRouge(p, name, violets)

    /** Ancien violet de A, B1, B2 (validé le 6 nov. 2026, remplacé le 30 nov.
     *  par le violet royal et or : VIOLET_A, VIOLET_B1, VIOLET_B2, plus bas).
     *  A : lancettes en dégradé d'indigo, couronne de l'oculus lilas, trèfles
     *  et oculus en argent contrasté. */
    val VIOLET_A_6NOV = violetOf(ROUGE_A_4NOV, "Violet indigo et argent — A")
    /** Ancien violet, B1 : moitiés d'amandes lilas et indigo profond, contour
     *  et médaillon en argent contrasté. */
    val VIOLET_B1_6NOV = violetOf(ROUGE_B1_4NOV, "Violet indigo et argent — B1")
    /** Ancien violet, B2 (B2-a) : branches de l'étoile en deux lilas proches,
     *  rubans nuit indigo, perles en argent. */
    val VIOLET_B2_6NOV = violetOf(ROUGE_B2_4NOV, "Violet indigo et argent — B2")
    /** Violet, C (ancienne rosace contemporaine, remplacée par la C2 :
     *  VIOLET_C2) : croix lilas lumineux, cœur ivoire froid, sans métal. */
    val VIOLET_C = violetOf(ROUGE_C, "Violet indigo — C")

    // NOIR (esthétique : monochrome, gothique, contemporain ; convient aussi aux
    // défunts et à la Toussaint) — VALIDÉE le 8 nov. 2026 : gris bleuté N3-b,
    // sans accent. Même répartition que la famille rouge, argent contrasté comme
    // métal (comme le violet), C sans métal. Écartée le même jour : N1-b, noir
    // et argent (noirs chauds, pierre #E6E1D8).
    /** N3-b, gris bleuté : gris graphite et ardoise froids (bleu discret),
     *  lumière gris perle froid, pierre #E0DBD2. */
    private val noirsBleutes = listOf("#15171A", "#202328", "#2A2D33", "#34383E", "#4F535A", "#696D75",
        "#DCDFE3", "#A9AEB5", "#83868E", "#CDCED2", "#F0F1F2", "#F2F3F4")
    val NOIR_BLEUTE_A = depuisRouge(ROUGE_A_4NOV, "Gris bleuté (N3-b) — A", noirsBleutes, c("#E0DBD2"))
    val NOIR_BLEUTE_B1 = depuisRouge(ROUGE_B1_4NOV, "Gris bleuté (N3-b) — B1", noirsBleutes, c("#E0DBD2"))
    /** Version du 8 nov. (étoile tout en #A9AEB5, sans lumière). */
    val NOIR_BLEUTE_B2_8NOV = depuisRouge(ROUGE_B2_4NOV, "Gris bleuté (N3-b) — B2", noirsBleutes, c("#E0DBD2"))
    /** Noir bleuté B2 — « de l'argent qui brille dans la nuit », VALIDÉE le
     *  26 nov. 2026 (N6). Sur la version du 8 nov. :
     *  - lumière 10 ;
     *  - la nuit : fond de l'étoile (rôle « acc », les 12 grands triangles
     *    entre les branches) #34383E → #171A1D ;
     *  - étoile d'un seul argent #C2C6CC (branches et petits triangles de
     *    base), modelée par 25 points de lumière en plus (starLight) ;
     *  - plombs #0C0D0F (0,16), plus sombres que le verre le plus sombre
     *    (#15171A, 0,20).
     *  Écartés : deux gris selon la lumière (N1, N2), biseau métallique
     *  (StarBevel, N7 doux et N8 marqué). */
    val NOIR_BLEUTE_B2 = NOIR_BLEUTE_B2_8NOV.let { p ->
        p.copy(lightAmount = 10.0, accent = c("#171A1D"), starLight = 25.0, lead = c("#0C0D0F"), leadFine = c("#0C0D0F"),
            overrides = p.overrides + listOf("branchA", "branchRoot", "branchAxis", "branchB", "branchAxisShade")
                .associateWith { c("#C2C6CC") })
    }
    val NOIR_BLEUTE_C = depuisRouge(ROUGE_C, "Gris bleuté (N3-b) — C", noirsBleutes, c("#E0DBD2"))

    // VERT (Temps ordinaire) — VALIDÉE le 9 nov. 2026, d'après les briefs de
    // l'autre IA : famille G1 « émeraude et forêt », même répartition que la
    // famille rouge (pierre et plombs du rouge), or pâle et ivoire en contraste.
    // Remplace VERT_IVOIRE_OR. Choix par dessin : A tel quel ; B1 « A2 »
    // (amandes émeraude et jade) ; B2 « B2-A » (branches jade clair du côté de
    // la lumière, émeraude du côté opposé) ; C « C1 » (croix vert pâle).
    /** G1 : forêt profonde, forêt, vert sombre, émeraude, émeraude moyen,
     *  vert moyen, vert pâle, vert clair, or (base, pâle), ivoire, ivoire du
     *  cœur de C. */
    private val vertsG1 = listOf("#0F2E22", "#154A35", "#1A5A40", "#1F6B4B", "#2E8A5E", "#47A274",
        "#A9D3A8", "#6FB08A", "#BE9C52", "#D9BC7A", "#F1EBDD", "#F3EFE3")
    private fun avec(p: RosacePalette, vararg o: Pair<String, String>) =
        p.copy(overrides = p.overrides + o.associate { (k, v) -> k to c(v) })
    val VERT_A = depuisRouge(ROUGE_A_4NOV, "Vert émeraude et forêt (G1) — A", vertsG1)
    /** B1 : moitiés des grandes amandes en jade #459675 (ombre #3A7F63) et
     *  émeraude #1F6B4B ; contour or. */
    val VERT_B1 = avec(depuisRouge(ROUGE_B1_4NOV, "Vert émeraude et forêt (G1) — B1", vertsG1),
        "almondA" to "#459675", "almondAShade" to "#3A7F63", "almondB" to "#1F6B4B")
    /** B2 : branches jade clair #8CC6A2 du côté de la lumière (et petits
     *  triangles de base), émeraude #4E9A70 du côté opposé. */
    val VERT_B2 = avec(depuisRouge(ROUGE_B2_4NOV, "Vert émeraude et forêt (G1) — B2", vertsG1),
        "branchAxis" to "#8CC6A2", "branchAxisShade" to "#4E9A70", "branchRoot" to "#8CC6A2")
    /** C : croix vert pâle #98CC9E, extrémités comprises. */
    val VERT_C = avec(depuisRouge(ROUGE_C, "Vert émeraude et forêt (G1) — C", vertsG1), "armEnd" to "#98CC9E")
        .copy(cross = c("#98CC9E"))
    /** C2 « Croix fleurie » — VERTE, RETENUE le 25 nov. 2026 (« V4-4 »).
     *  Construite sur la répartition de MARIAL_C2 (c2Palette). Chemin : la
     *  transposition de la bleue (famille G1, claire) était trop pastel à côté
     *  des rosaces vertes validées A, B1, B2 ; exploration de huit familles,
     *  puis « émeraude et forêt profond » (valeurs de A, B1, B2), or soutenu,
     *  pétales émeraude éclaircis à 0,74 (même teinte 157,6° et même
     *  saturation relative 0,124 que #6FB08A), flammes éclaircies pour garder
     *  l'écart pétale / flamme (#B1DDB0), croix non éclairée et ramenée à la
     *  teinte du fond (#0B2F1E, 160° ; éclairée, elle passait du gris
     *  ardoise en haut au presque noir en bas). Lumière directionnelle 15.
     *  Rendu de référence : V4-4-croix-non-eclairee-emeraude.
     *  Couleurs : croix #0B2F1E, bordure #154A35, fond extérieur #1F6B4B,
     *  fond #2E8A5E, pétales #76BA92, flammes #B1DDB0, or #E7B64A,
     *  hostie #F2E8CE, plombs #242D28. */
    val VERT_C2: RosacePalette by lazy {
        c2Palette("Vert émeraude et forêt — C2 Croix fleurie",
            "#0B2F1E", "#154A35", "#1F6B4B", "#2E8A5E", "#76BA92", "#B1DDB0", light = 15.0, gold = OR_SOUTENU)
            .copy(unlitCross = true)
    }

    /** Palette de la rosace C2 « Croix fleurie », construite sur la
     *  répartition de MARIAL_C2 (hostie ivoire #F2E8CE ; anneau, triangles du
     *  calice et pointes en or #D9BE7A, non éclairé) : on ne donne que les six
     *  couleurs propres à la palette, les plombs et la lumière directionnelle.
     *  Les étiquettes du dessin C (diagonales, abords, lancettes, panneaux)
     *  suivent les pétales, les flammes et le fond. */
    fun c2Palette(name: String, cross: String, border: String, fieldOuter: String, field: String,
                  petal: String, flame: String, lead: String = "#242D28", light: Double = 20.0,
                  gold: String = "#D9BE7A"): RosacePalette =
        MARIAL_C2.copy(name = name, lightAmount = light,
            // or : anneau et triangles du calice (centre.second) et pointes
            // (gold) ; même couleur, donc jamais éclairée (rosacePieceColor)
            centre = MARIAL_C2.centre.first to c(gold), gold = c(gold),
            outer = c(field) to c(field), middle = c(flame) to c(field),
            deepBig = c(border), cross = c(cross), lead = c(lead),
            overrides = MARIAL_C2.overrides + mapOf(
                "armEnd" to c(cross), "diagonal" to c(petal), "panelEnd" to c(flame),
                "lancet" to c(petal), "panel" to c(field),
                "petal" to c(petal), "flame" to c(flame), "fieldOuter" to c(fieldOuter)))

    /** Or soutenu de la C2 verte (24 nov. 2026), plus saturé et plus
     *  joyeux que l'or pâle #D9BE7A de la mariale (saturation 0,135 au lieu
     *  de 0,092). */
    const val OR_SOUTENU = "#E7B64A"

    /** Remplace des couleurs exactes (hex) dans toutes les couleurs d'une
     *  palette (rôles et étiquettes), comme depuisRouge mais pour quelques
     *  teintes seulement. */
    private fun remplacer(p: RosacePalette, map: Map<String, String>): RosacePalette {
        val src = map.map { (a, b) -> c(a) to c(b) }
        fun m(x: ColorRGBa): ColorRGBa =
            src.firstOrNull { (a, _) -> abs(a.r - x.r) < 1e-4 && abs(a.g - x.g) < 1e-4 && abs(a.b - x.b) < 1e-4 }?.second ?: x
        return p.copy(
            outer = m(p.outer.first) to m(p.outer.second),
            middle = m(p.middle.first) to m(p.middle.second),
            centre = m(p.centre.first) to m(p.centre.second),
            deep = m(p.deep), deepBig = m(p.deepBig), accent = m(p.accent), gold = m(p.gold),
            cross = m(p.cross), veryPale = m(p.veryPale),
            overrides = p.overrides.mapValues { (_, v) -> m(v) })
    }


    /** VIOLET C2 « Croix fleurie » (Avent, Carême) — VALIDÉE le 29 nov. 2026
     *  (rendu VR-J2 de l'étape 26, 26 étapes d'exploration avec l'autre IA).
     *  Violet royal (293°) et or soutenu ; verre profond, sans lavande :
     *  - croix #2F1061 (0,28 · 0,13), un seul verre, éclairée par le haut
     *    seulement (roleLight 5), extrémités sous la bordure en or (crossEnds) ;
     *  - quatre pétales identiques #9274E7 + 4 points (≈ 0,69), en damier
     *    ± 3 entre leurs pièces, inversé dans deux pétales opposés (clarté
     *    moyenne inchangée), sans lumière directionnelle (flowerLight 0) ;
     *  - fond #6143A9 / fond extérieur #4D318C, 2 points sous la base (au
     *    moins 0,09 sous les pétales), verre vivant ± 8 % et ± 10 % ;
     *  - bordure : fond extérieur − 5 points, sans verre vivant ni lumière ;
     *  - flammes, calice, anneau et accents cardinaux en or soutenu ; or
     *    modelé 4, sans virage vers le miel ;
     *  - lumière 10 du haut (skew 0,35), le bas ne s'assombrit pas
     *    (lightShadow 0) ; plombs #08070B. */
    val VIOLET_C2: RosacePalette by lazy {
        val croix = c("#2F1061")
        val base = c2Palette("Violet royal — C2 Croix fleurie", "#2F1061", "#382069", "#4D318C", "#6143A9", "#9274E7",
            OR_SOUTENU, lead = "#08070B", light = 10.0, gold = OR_SOUTENU)
        base.copy(unlitCross = true, roleLight = mapOf("cross" to 5.0), crossEnds = c(OR_SOUTENU),
            overrides = base.overrides + ("armEnd" to croix),
            leadFine = c("#08070B"), goldFlameLight = 0.0, flowerLight = 0.0,
            goldLight = 4.0, goldShadowHue = 0.0, lightSkew = 0.35, lightShadow = 0.0,
            pieceVariation = 8.0, pieceChromaVariation = 0.10, petalVariation = 0.0, varyCross = false,
            glassLift = 4.0, fieldLift = -2.0, varyBorder = false, unlitBorder = true,
            deepBig = OkLab.lighten(c("#4D318C"), -0.05),
            petalChecker = 3.0, petalCheckerAlternate = true)
    }

    /** Base du violet royal de A, B1, B2 : transposition de VIOLET_C2 aux
     *  trois dessins, comme les familles dérivées du rouge (répartition rouge
     *  du 4 nov., teinte par teinte) : grenat → #2F1061, carmin → #40227C,
     *  rubis foncé → #4D318C, rubis → #6143A9, écarlate → #775AC5, écarlate
     *  clair → #8365D5, ambre cuivré → #9274E7, ambre → #9E81F5 ; or chaud →
     *  #DBA325, or clair → or soutenu ; ivoire chaud → ivoire de l'hostie
     *  #F2E8CE. Plombs #08070B. Les violets eux-mêmes sont ensuite remplacés
     *  par l'échelle à 289° (violetsRoyaux289). */
    private val violetsRoyaux = listOf("#2F1061", "#40227C", "#4D318C", "#6143A9", "#775AC5", "#8365D5",
        "#9E81F5", "#9274E7", "#DBA325", OR_SOUTENU, "#F2E8CE", "#F3EBDC")
    private fun violetRoyalOf(p: RosacePalette, name: String) = depuisRouge(p, name, violetsRoyaux)
        .copy(lightAmount = 10.0, lightShadow = 0.0, lead = c("#08070B"), leadFine = c("#08070B"))

    /** Échelle du violet royal de A, B1, B2 (30 nov. 2026) : douze violets à
     *  289° (4° plus bleus que la C2, pour la même impression : la C2 a plus
     *  d'or au contact du violet), clarté OKLab de 0,94 à 0,20, saturation de
     *  la C2 (au maximum possible à l'écran pour les pâles et les sombres).
     *  W1 n'est pas employé ; W6 seulement par A. Indice = W1 … W12. */
    private val violetsRoyaux289 = listOf("", "#E9E9FF", "#D1CEFE", "#BBB3FE", "#A696FE", "#917DF0", "#7D67D8",
        "#6953BD", "#5942A7", "#493290", "#3A217B", "#290F60", "#190045")
    private fun w(i: Int) = c(violetsRoyaux289[i])

    // VIOLET ROYAL ET OR (Avent, Carême) — VALIDÉE le 30 nov. 2026 pour A, B1,
    // B2 (la C2 le 29 nov. : VIOLET_C2). Une seule logique pour les trois :
    // centre pâle → bordure presque noire, encadrements plus sombres que les
    // ouvertures voisines, aucune alternance ni placement aléatoire, pas de
    // verre vivant ; lumière 20 du haut (skew 0,35), bas non assombri ;
    // bordure sans lumière ; or modelé (goldLight 4). Remplace le violet
    // indigo et argent du 6 nov. (VIOLET_A_6NOV, _B1_6NOV, _B2_6NOV). Chemin
    // complet : document « Palette violette royale des rosaces 2026-11-30 ».

    /** Violet royal et or, A : lobes du centre W2 autour du cœur ivoire,
     *  anneau W12 ; petites lancettes de l'oculus W3 ; petits écoinçons
     *  intérieurs W6 ; lancettes intermédiaires W4 / W5 ; écoinçons d'arc
     *  W7 ; grands écoinçons W9 ; grandes lancettes pied W8, milieu W10,
     *  tête W11 ; lunules W11 ; bordure W12. Trèfles intérieurs en or
     *  soutenu, extérieurs en or chaud #DBA325. */
    val VIOLET_A: RosacePalette by lazy {
        violetRoyalOf(ROUGE_A_4NOV, "Violet royal et or — A").copy(
            overrides = mapOf("oculus.oc_in" to w(2), "oculus.oc_out" to w(12), "oc_lancet" to w(3),
                "spandrel1.inner" to w(6), "sub_lancet.field0" to w(4), "sub_lancet.field1" to w(5),
                "arch_spandrel" to w(7), "head_lune" to w(11), "spandrel1.outer" to w(9),
                "lancet2.inner" to w(8), "lancet2.middle" to w(10), "lancet2.head" to w(11),
                "spandrel2" to w(12), "h2_core" to c("#DBA325")),
            lightAmount = 20.0, goldLight = 4.0, unlitBorder = true)
    }
    /** Violet royal et or, B1 : grandes amandes W3 (ombre W4) et W7, avec
     *  l'alternance « axe » de la palette blanche ; fond W9 ; petites amandes
     *  W10 ; couronne pied W8, milieu W10, accolade W11 ; bordure W12 ;
     *  contour des amandes or chaud, cœur et pastilles or soutenu. */
    val VIOLET_B1: RosacePalette by lazy {
        val p = violetRoyalOf(ROUGE_B1_4NOV, "Violet royal et or — B1")
        p.copy(deepBig = w(12), accent = w(9),
            overrides = p.overrides + mapOf("almondA" to w(3), "almondAShade" to w(4), "almondB" to w(7),
                "almondA#axis" to w(7), "almondAShade#axis" to w(7), "almondB#axis" to w(3), "small" to w(10),
                "footA" to w(8), "footB" to w(8), "middleA" to w(10), "middleB" to w(10), "ogeeA" to w(11), "ogeeB" to w(11)),
            lightAmount = 20.0, goldLight = 4.0, varyBorder = false, unlitBorder = true)
    }
    /** Violet royal et or, B2 : étoile pâle sur fond presque noir (comme la
     *  B2 noire) ; branches #A99AFF côté lumière et #8874E6, petits triangles
     *  #BEB7FE ; fond entre les branches et anneau du médaillon W12, fond
     *  autour de l'étoile W11 ; couronne et bordure comme B1 ; lumière propre
     *  de l'étoile 10, comme le rouge B2 « éclat ». */
    val VIOLET_B2: RosacePalette by lazy {
        val p = violetRoyalOf(ROUGE_B2_4NOV, "Violet royal et or — B2")
        p.copy(middle = p.middle.first to w(12), centre = p.centre.first to w(12), deepBig = w(12), accent = w(11),
            overrides = p.overrides + mapOf("branchAxis" to c("#A99AFF"), "branchAxisShade" to c("#8874E6"),
                "branchRoot" to c("#BEB7FE"),
                "footA" to w(8), "footB" to w(8), "middleA" to w(10), "middleB" to w(10), "ogeeA" to w(11), "ogeeB" to w(11)),
            lightAmount = 20.0, starLight = 10.0, goldLight = 4.0, varyBorder = false, unlitBorder = true)
    }

    // NOEL (blanc, ivoire et or) : placé après les familles dérivées du rouge,
    // car NOEL_B1 et NOEL_B2 en dépendent (ordre d'initialisation de l'objet).
    /** Blanc, ivoire et or : palettes de Noël des rosaces, VALIDÉES le 11 nov.
     *  2026 (briefs de l'autre IA, 10 et 11 nov.). Remplacent celles du 3 nov.
     *  (base blanc #FFFDF8, nacre froide #E9EEF1, ivoire #F2EBDD, champagne
     *  #E8D6AE, or #D0A64D, or ancien #A98543), dont la nacre froide donnait
     *  des zones « bleu glacier » dans A. Une seule palette blanche par dessin.
     *  Teintes : blanc #FFFFFF / #FFFDF8, ivoire #F5F1E7, ivoire soutenu
     *  #E7D9B9, or pâle doux #E6CF91, or ivoire lumineux #E8D6A6, champagne
     *  doux #DCCB9F, or champagne #E8BE5A, or soutenu #D9A441, or ombré
     *  #C99D4B, or intermédiaire #B88935 (trèfles de A). Pierre #D0C7B5,
     *  plombs #4A453D, contours fins #655F53 (inchangés depuis le 3 nov.).
     *  Principe : grandes surfaces blanches et ivoire, or réservé aux petites
     *  pièces et aux points focaux (croix de C, rubans de B2). */
    private val noelPierre = c("#D0C7B5")
    private val noelPlomb = c("#4A453D")
    private val noelPlombFin = c("#655F53")
    /** Répartition de la famille rouge (dessins B), teintes blanches : ivoire
     *  soutenu, or ombré, ivoire, blanc, ivoire soutenu ×2, or champagne ×4,
     *  blanc ×2 (même ordre que teintesRouges). */
    private fun noelB(contour: String = "#E8BE5A") = listOf("#E7D9B9", "#C99D4B", "#F5F1E7", "#FFFFFF", "#E7D9B9", "#E7D9B9",
        "#E8BE5A", "#E8BE5A", contour, "#E8BE5A", "#FFFFFF", "#FFFFFF")

    /** Noël, A (médiévale), « D » : centre A3 (cœur or champagne, six ronds
     *  or ivoire lumineux, anneau ivoire soutenu, pétales ivoire, douze cœurs
     *  des têtes en or soutenu, petites pointes or champagne) ; grandes
     *  surfaces blanches et ivoire, un peu plus claires du côté de la lumière
     *  (#lit) et un cran plus soutenues ailleurs ; trèfles de la bordure en or
     *  intermédiaire #B88935. */
    val NOEL_A = RosacePalette(
        name = "Blanc, ivoire et or (Noël) — A",
        outer = c("#F5F1E7") to c("#F5F1E7"),
        middle = c("#F5F1E7") to c("#F5F1E7"),
        centre = c("#E8BE5A") to c("#E7D9B9"),
        deep = c("#E8D6A6"),
        deepBig = c("#E6CF91"),
        accent = c("#F5F1E7"),
        gold = c("#B88935"),
        cross = c("#FFFFFF"),
        veryPale = c("#E8D6A6"),
        stone = noelPierre, lead = noelPlomb, leadFine = noelPlombFin,
        overrides = mapOf(
            "lancet2.inner" to c("#FFFFFF"), "lancet2.inner#shade" to c("#F5F1E7"),
            "lancet2.middle" to c("#F5F1E7"), "lancet2.middle#lit" to c("#FFFFFF"),
            "lancet2.head" to c("#E7D9B9"), "lancet2.head#lit" to c("#F5F1E7"),
            "spandrel2" to c("#DCCB9F"), "spandrel2#lit" to c("#E8D6A6"),
            "sub_lancet.field0" to c("#F5F1E7"), "sub_lancet.field0#lit" to c("#FFFFFF"),
            "sub_lancet.field1" to c("#E7D9B9"), "sub_lancet.field1#lit" to c("#F5F1E7"),
            "head_lune" to c("#E8D6A6"), "head_lune#lit" to c("#E6CF91"),
            "arch_spandrel" to c("#F5F1E7"), "arch_spandrel#lit" to c("#FFFFFF"),
            "spandrel1.outer" to c("#E6CF91"), "spandrel1.outer#lit" to c("#E8D6A6"),
            "spandrel1.inner" to c("#E8BE5A"),
            "oc_lancet" to c("#F5F1E7"),
            "head_core" to c("#D9A441"))
    )

    /** Noël, B1 (amandes), « C4 » et contour ivoire (B1-2) : moitiés des
     *  grandes amandes en or champagne (côté A) et ivoire soutenu (côté B) ;
     *  de part et d'autre de chaque axe, une amande entièrement or et une
     *  entièrement ivoire soutenu (qualificatif #axis) ; contour des amandes
     *  ivoire ; petites amandes or champagne ; centre or ivoire lumineux. */
    val NOEL_B1 = avec(depuisRouge(ROUGE_B1_4NOV, "Blanc, ivoire et or (Noël) — B1", noelB("#F5F1E7"), noelPierre),
        "almondA" to "#E8BE5A", "almondAShade" to "#E8BE5A", "almondB" to "#E7D9B9",
        "almondA#axis" to "#E7D9B9", "almondAShade#axis" to "#E7D9B9", "almondB#axis" to "#E8BE5A",
        "small" to "#E8BE5A")
        .let { it.copy(centre = c("#E8D6A6") to it.centre.second, lead = noelPlomb, leadFine = noelPlombFin) }

    /** Noël, B2 (étoile), « B2-K » : branches ivoire #F5F1E7, fond de
     *  l'étoile blanc #FFFDF8, rubans or champagne continus (jusqu'à l'anneau,
     *  petits triangles des croisements compris), anneau or pâle doux,
     *  médaillon ivoire et étoile du médaillon or pâle doux. */
    val NOEL_B2 = avec(depuisRouge(ROUGE_B2_4NOV, "Blanc, ivoire et or (Noël) — B2", noelB(), noelPierre),
        "branchA" to "#F5F1E7", "branchB" to "#F5F1E7", "branchAxis" to "#F5F1E7", "branchAxisShade" to "#F5F1E7",
        "branchRoot" to "#E8BE5A", "medallionStar" to "#E6CF91")
        .let { it.copy(middle = it.middle.first to c("#E8BE5A"), accent = c("#FFFDF8"), centre = it.centre.first to c("#E6CF91"),
            veryPale = c("#F5F1E7"), lead = noelPlomb, leadFine = noelPlombFin) }

    /** Noël, C (contemporaine), « C1 » : croix en or soutenu (extrémités
     *  comprises) sur un cœur blanc ; abords en or pâle doux, rond central
     *  ivoire ; diagonales ivoire soutenu de la base à la pointe, prolongées
     *  d'ivoire ; panneaux ivoire, bord blanc. */
    val NOEL_C = RosacePalette(
        name = "Blanc, ivoire et or (Noël) — C",
        outer = c("#E6CF91") to c("#E6CF91"),
        middle = c("#E6CF91") to c("#E6CF91"),
        centre = c("#FFFFFF") to c("#F5F1E7"),
        deep = c("#E7D9B9"),
        deepBig = c("#FFFFFF"),
        accent = c("#E7D9B9"),
        gold = c("#E8BE5A"),
        cross = c("#D9A441"),
        veryPale = c("#F5F1E7"),
        stone = noelPierre, lead = noelPlomb, leadFine = noelPlombFin,
        overrides = mapOf("armEnd" to c("#D9A441"), "panelEnd" to c("#FFFFFF"), "lancet" to c("#E7D9B9"),
            "panel" to c("#F5F1E7"), "diagonal" to c("#F5F1E7"))
    )

    /** Noël, C2 (croix fleurie) — blanc, ivoire et or — VALIDÉE le 1er déc.
     *  2026 (rendu de référence D5, 21 étapes). Le blanc domine, l'or vient en
     *  accents ; un seul or, l'or champagne #E8BE5A de NOEL_A, B1, B2.
     *  - hostie blanc #FFFFFF ; anneau autour de l'hostie et bordure or ivoire
     *    clair #F3E4BC ; calice (triangles) or pâle lumineux #F4D489 ;
     *  - croix « de lumière » : segments autour de l'hostie ivoire très clair
     *    #FAF1DC (« cross#in »), bras or ivoire clair #F3E4BC, extrémités sous
     *    la bordure or champagne #E8BE5A (crossEnds) ;
     *  - flammes et pointes des pétales or champagne #E8BE5A ; pétales blancs
     *    #FFFFFF ; fond intérieur #FAF8F2 ; fond extérieur ivoire #F5F1E7 ;
     *  - plombs noirs #2A292B (structure et plombs fins), plombs fins épaissis
     *    (fineLeadFactor 1,2), texture du verre 0,13 (glassTexture) ;
     *  - pas de lumière directionnelle (les blancs ne peuvent qu'en griser) ;
     *    or légèrement modelé (goldLight 4).
     *  Chemin : document « Palette blanc ivoire or des rosaces » (C2). */
    val NOEL_C2: RosacePalette by lazy {
        val p = c2Palette("Blanc, ivoire et or (Noël) — C2", "#F3E4BC", "#F3E4BC", "#F5F1E7", "#FAF8F2", "#FFFFFF", "#E8BE5A",
            lead = "#2A292B", light = 0.0, gold = "#E8BE5A")
        p.copy(centre = p.centre.first to c("#F3E4BC"),
            overrides = p.overrides + mapOf("host" to c("#FFFFFF"), "calyx" to c("#F4D489"), "armEnd" to c("#F3E4BC"),
                "cross#in" to c("#FAF1DC")),
            symQualifiers = true, crossEnds = c("#E8BE5A"), stone = noelPierre, leadFine = c("#2A292B"),
            lightShadow = 0.0, unlitCross = true, goldLight = 4.0, goldShadowHue = 0.0,
            glassTexture = 0.13, fineLeadFactor = 1.2)
    }

    // ROSE (Gaudete, Lætare), C2 « Croix fleurie » — EXPLORATION, étape 1
    // (1er déc. 2026). Aucune C2 rose n'existe encore ; GRENAT_OR (2 nov.)
    // reste la palette de A, B et C. Cinq familles de rose, une variante
    // chacune, pour choisir une direction avant de l'affiner, puis de la
    // transposer à A, B1 et B2. Valeurs calculées en OKLab (clarté L,
    // saturation C, teinte h) ; hostie ivoire #F2E8CE, comme les autres C2.
    // Les familles 1 à 4 (fond profond) reprennent les réglages de lumière
    // et de verre de VIOLET_C2, validée le 29 nov. ; la famille 5 (fond
    // clair) reprend ceux de NOEL_C2 (pas de lumière directionnelle).

    /** Réglages communs des familles roses à fond profond (ceux de
     *  VIOLET_C2) : croix non éclairée sauf par le haut (5), extrémités sous
     *  la bordure en or, pétales en damier ± 3 sans lumière, verre vivant
     *  ± 8 % / ± 10 %, bordure sans lumière ni verre vivant, lumière 10. */
    private fun roseC2Profonde(name: String, cross: String, border: String, fieldOuter: String, field: String,
                               petal: String, flame: String, lead: String = "#0C080A"): RosacePalette {
        val base = c2Palette(name, cross, border, fieldOuter, field, petal, flame,
            lead = lead, light = 10.0, gold = OR_SOUTENU)
        return base.copy(unlitCross = true, roleLight = mapOf("cross" to 5.0), crossEnds = c(OR_SOUTENU),
            overrides = base.overrides + ("armEnd" to c(cross)),
            leadFine = c(lead), goldFlameLight = 0.0, flowerLight = 0.0,
            goldLight = 4.0, goldShadowHue = 0.0, lightSkew = 0.35, lightShadow = 0.0,
            pieceVariation = 8.0, pieceChromaVariation = 0.10, petalVariation = 0.0, varyCross = false,
            glassLift = 4.0, fieldLift = -2.0, varyBorder = false, unlitBorder = true,
            petalChecker = 3.0, petalCheckerAlternate = true)
    }

    /** Rose et nacre (famille 5, à fond clair) : croix prune #552038, fond
     *  extérieur rose poudré #E2ADBC, fond nacre rosé #F6D7DB, pétales
     *  #FEF0EF, flammes et or champagne #E8BE5A (celui de NOEL_C2) ; réglages
     *  de NOEL_C2 (pas de lumière directionnelle, or modelé 4). Seule la
     *  bordure varie (et, à partir de l'étape 3, la croix). */
    private fun roseNacreC2(name: String, border: String, cross: String = "#552038"): RosacePalette =
        c2Palette(name, cross, border, "#E2ADBC", "#F6D7DB", "#FEF0EF",
            "#E8BE5A", lead = "#1E1418", light = 0.0, gold = "#E8BE5A")
            .copy(crossEnds = c("#E8BE5A"), leadFine = c("#1E1418"), lightShadow = 0.0, unlitCross = true,
                goldLight = 4.0, goldShadowHue = 0.0)

    /** Étape 1 : cinq familles (nom de fichier, palette). Valeurs (L · C · h) :
     *  1. Grenat et or enrichie (teintes 0–5°, rose poudré sur grenat) :
     *     croix #3F1021 (0,26 · 0,075), bordure #561A2D (0,32), fond extérieur
     *     #6F233A (0,38), fond #86304A (0,44 · 0,12), pétales #DA9EAF
     *     (0,76 · 0,075), flammes en or soutenu.
     *  2. Rose liturgique sur violet (teintes 338–352°) : croix violet royal
     *     #2F1061 de VIOLET_C2, bordure prune #4E1741 (0,31), fond extérieur
     *     #6B2153 (0,38), fond #893466 (0,46 · 0,13), pétales #D98DAE
     *     (0,73 · 0,10), flammes en or soutenu.
     *  3. Rose aurore (bordeaux 12–20°, pétales pêche 32°) : croix #3F0B17,
     *     bordure #561521, fond extérieur #762B33, fond #984649 (0,50 · 0,11),
     *     pétales #EBB1A5 (0,81 · 0,07), flammes en or soutenu.
     *  4. Framboise ton sur ton (358°, un seul rose) : croix #3D041F,
     *     bordure #56062E, fond extérieur #740D3F, fond #932155 (0,45 · 0,155),
     *     pétales #DB82A1 (0,71 · 0,115), flammes blush #F1C7D4 (0,87) ; l'or
     *     ne reste qu'à l'anneau, au calice, aux pointes et aux extrémités.
     *  5. Rose et nacre (fond clair) : croix prune #552038 (0,33), bordure
     *     #AD5D7B (0,58), fond extérieur rose poudré #E2ADBC (0,80), fond nacre
     *     rosé #F6D7DB (0,905), pétales #FEF0EF (0,965), flammes et or
     *     champagne #E8BE5A (celui de NOEL_C2), pas de lumière directionnelle. */
    val ROSE_C2_PISTES_1: List<Pair<String, RosacePalette>> by lazy {
        val nacre = roseNacreC2("Rose et nacre — C2 (étape 1)", "#AD5D7B")
        listOf(
            "R1-grenat-or-enrichie" to roseC2Profonde("Rose grenat et or enrichie — C2 (étape 1)",
                "#3F1021", "#561A2D", "#6F233A", "#86304A", "#DA9EAF", OR_SOUTENU),
            "R2-rose-liturgique-sur-violet" to roseC2Profonde("Rose liturgique sur violet — C2 (étape 1)",
                "#2F1061", "#4E1741", "#6B2153", "#893466", "#D98DAE", OR_SOUTENU),
            "R3-rose-aurore" to roseC2Profonde("Rose aurore — C2 (étape 1)",
                "#3F0B17", "#561521", "#762B33", "#984649", "#EBB1A5", OR_SOUTENU),
            "R4-framboise-ton-sur-ton" to roseC2Profonde("Framboise ton sur ton — C2 (étape 1)",
                "#3D041F", "#56062E", "#740D3F", "#932155", "#DB82A1", "#F1C7D4"),
            "R5-rose-et-nacre" to nacre)
    }

    /** Étape 2 (1er déc. 2026) : deux directions retenues, grenat et or
     *  (celle de A, B1, B2) et rose et nacre (R5). Constat de l'étape 1 : un
     *  fond rose de clarté moyenne (0,38–0,50) et de saturation modérée
     *  (0,11–0,13) fait « vieux rose », vieillot (R1, R2, R3) ; le rose
     *  fonctionne profond et franc (R4) ou clair et lumineux (R5).
     *  Grenat (une seule chose change par rapport à R1) :
     *  - G1 « fidèle » : les couleurs de GRENAT_OR telles quelles, croix claire
     *    #F5E6DA comme dans A, B1, B2 ; bordure #561A2D, fond extérieur
     *    #6E2238, fond #7E2C44, pétales #DDA7B6 ;
     *  - G2 « grenat franc » : fond de R1 plus saturé (+ 0,03), même clarté :
     *    bordure #5E0C2C, fond extérieur #791038, fond #902047 (0,44 · 0,15) ;
     *  - G3 « grenat profond » : fond de R1 plus sombre (− 0,05), même
     *    saturation : bordure #460F22, fond extérieur #5E162F, fond #71203A.
     *  Nacre (seule la bordure de R5, #AD5D7B jugée vieillotte, change) :
     *  - N1 prune #552038, comme la croix ;
     *  - N2 framboise profonde #740D3F (0,37 · 0,14, fond extérieur de R4) ;
     *  - N3 rose vif #C25485 (0,60 · 0,15) ;
     *  - N4 rose poudré #E2ADBC, comme le fond extérieur. */
    val ROSE_C2_PISTES_2: List<Pair<String, RosacePalette>> by lazy {
        val g1 = roseC2Profonde("Rose grenat et or, fidèle — C2 (étape 2)",
            "#F5E6DA", "#561A2D", "#6E2238", "#7E2C44", "#DDA7B6", OR_SOUTENU)
        listOf(
            "G1-grenat-fidele-croix-claire" to g1.copy(roleLight = emptyMap(),
                overrides = g1.overrides + ("armEnd" to c("#F5E6DA"))),
            "G2-grenat-franc" to roseC2Profonde("Rose grenat franc et or — C2 (étape 2)",
                "#3F1021", "#5E0C2C", "#791038", "#902047", "#DA9EAF", OR_SOUTENU),
            "G3-grenat-profond" to roseC2Profonde("Rose grenat profond et or — C2 (étape 2)",
                "#3F1021", "#460F22", "#5E162F", "#71203A", "#DA9EAF", OR_SOUTENU),
            "N1-nacre-bordure-prune" to roseNacreC2("Rose et nacre, bordure prune — C2 (étape 2)", "#552038"),
            "N2-nacre-bordure-framboise" to roseNacreC2("Rose et nacre, bordure framboise — C2 (étape 2)", "#740D3F"),
            "N3-nacre-bordure-rose-vif" to roseNacreC2("Rose et nacre, bordure rose vif — C2 (étape 2)", "#C25485"),
            "N4-nacre-bordure-poudre" to roseNacreC2("Rose et nacre, bordure rose poudré — C2 (étape 2)", "#E2ADBC"))
    }

    /** Étape 3 (1er déc. 2026), d'après les rendus de l'étape 2 :
     *  - G2 : belle croix #3F1021, mais fond vieillot, à cause des « taches »
     *    du verre et d'une teinte trop foncée, grisâtre ; G1 : fond vieillot,
     *    souhait d'une croix rose clair et de pétales plus clairs qu'elle ou
     *    blancs ; G3 : croix pas assez détachée du fond ;
     *  - N1 : bordure et croix prune trop loin du fond ; N2 : la bordure
     *    framboise s'intègre bien, essayer la croix de la même teinte ;
     *    N3 : rose bonbon ; N4 : trop uni.
     *  Grenat :
     *  - H1 : G2 avec la texture du verre réduite à 0,13 (celle de NOEL_C2),
     *    seul changement, pour vérifier que les « taches » en sont la cause ;
     *  - H2 : H1 avec un fond plus clair et plus pur : bordure #661031
     *    (0,34 · 0,12), fond extérieur #86143F (0,41 · 0,15), fond #9E244F
     *    (0,47 · 0,16), au lieu de 0,32 / 0,38 / 0,44 ;
     *  - H3 : H2 avec la croix rose clair #ECA7BB (0,80 · 0,085) et les
     *    pétales ivoire #F5E6DA (la croix de A, B1, B2 et de G1) ;
     *  - H4 : H2 avec la croix rose clair #ECA7BB et les pétales rose très
     *    clair #F9D7E0 (0,91 · 0,04).
     *  Nacre (bordure et croix de la même teinte) :
     *  - N5 : framboise #740D3F (0,37 · 0,14), celle de N2 ;
     *  - N6 : framboise plus claire #912455 (0,45 · 0,15), pour rapprocher
     *    la croix et la bordure du fond. */
    val ROSE_C2_PISTES_3: List<Pair<String, RosacePalette>> by lazy {
        fun texture(p: RosacePalette) = p.copy(glassTexture = 0.13)
        fun croixClaire(p: RosacePalette) = p.copy(roleLight = emptyMap(),
            overrides = p.overrides + ("armEnd" to p.cross))
        val h1 = texture(roseC2Profonde("Rose grenat franc et or, texture 0,13 — C2 (étape 3)",
            "#3F1021", "#5E0C2C", "#791038", "#902047", "#DA9EAF", OR_SOUTENU))
        val h2 = texture(roseC2Profonde("Rose grenat lumineux et or — C2 (étape 3)",
            "#3F1021", "#661031", "#86143F", "#9E244F", "#DA9EAF", OR_SOUTENU))
        val h3 = croixClaire(texture(roseC2Profonde("Rose grenat, croix rose clair, pétales ivoire — C2 (étape 3)",
            "#ECA7BB", "#661031", "#86143F", "#9E244F", "#F5E6DA", OR_SOUTENU)))
        val h4 = croixClaire(texture(roseC2Profonde("Rose grenat, croix rose clair, pétales rose très clair — C2 (étape 3)",
            "#ECA7BB", "#661031", "#86143F", "#9E244F", "#F9D7E0", OR_SOUTENU)))
        listOf(
            "H1-grenat-franc-texture-013" to h1,
            "H2-grenat-lumineux" to h2,
            "H3-croix-rose-clair-petales-ivoire" to h3,
            "H4-croix-rose-clair-petales-rose-tres-clair" to h4,
            "N5-nacre-croix-et-bordure-framboise" to roseNacreC2("Rose et nacre, croix et bordure framboise — C2 (étape 3)",
                "#740D3F", cross = "#740D3F"),
            "N6-nacre-croix-et-bordure-framboise-claire" to roseNacreC2("Rose et nacre, croix et bordure framboise claire — C2 (étape 3)",
                "#912455", cross = "#912455"))
    }

    /** Étape 4 (1er déc. 2026), brief de l'autre IA : huit versions, H4 et R5
     *  telles quelles (références), puis six directions P1 à P6. Réglages
     *  communs des P (règles du brief) : aucune lumière directionnelle, pas de
     *  verre vivant (pas de patchwork), texture du verre 0,13 (subtile),
     *  plombs #1E1418 (presque noirs, brun très sombre : ceux de R5 ; le brief
     *  demande « brun-gris, jamais noir pur »), hostie ivoire #F2E8CE commune
     *  aux C2, extrémités des bras sous la bordure en or, or modelé 4. La
     *  bordure n'est pas décrite par le brief : elle reprend la croix quand la
     *  croix est profonde (leçon de N5), sinon un rose plus profond que le
     *  fond extérieur. Valeurs OKLab (clarté · saturation · teinte) :
     *  - P1 « rose de lumière » (valeurs du brief) : fond extérieur #B94E70
     *    (0,57 · 0,14), fond #D98CA1 (0,72 · 0,10), croix #C66A87 (0,64 ·
     *    0,12), pétales ivoire #FFF9F1, or champagne #E8BE72, bordure #A0395D
     *    (0,50 · 0,14) ;
     *  - P2 « framboise et or » : fond extérieur #9E244F (0,47 · 0,16, fond de
     *    H2), fond #BB456A (0,56 · 0,155), croix et bordure framboise profond
     *    #740D3F (N5), pétales #FFF9F1, or #E8BE72 ;
     *  - P3 « rose nacre » : fond extérieur rose poudré #D894A8 (0,74 ·
     *    0,085), fond ivoire rosé #FEEBEB (0,955), croix champagne rosé
     *    #F0C4C6 (0,86 · 0,05), pétales #FFFAF7, or champagne clair #F4D392,
     *    bordure #C97F96 (0,68 · 0,095) ;
     *  - P4 « pétales rosés » : fond extérieur #CE718B (0,66 · 0,12), fond
     *    #ECB2C0 (0,82 · 0,07), croix et bordure #912455 (N6), pétales :
     *    pièces intérieures ivoire #FFF9F1, pièces extérieures rose très pâle
     *    #FADBE1 (0,92 · 0,035), identiques dans les quatre pétales
     *    (symQualifiers), plus le damier ± 3 de VIOLET_C2 (ivoire / blanc) ;
     *  - P5 « rose profond et ivoire » : fond extérieur #94234A (0,45 ·
     *    0,15), fond #BB5172 (0,58 · 0,14), croix ivoire rosé #FBE0E1 (0,93 ·
     *    0,03), pétales #FFF9F1, bordure #76183A (0,38 · 0,13), or #E8BE72 ;
     *  - P6 « or et rose inversés » : fond extérieur #C06580 (0,62 · 0,12),
     *    fond #E8AABA (0,80 · 0,075), croix or champagne #E8BE5A (celui de
     *    NOEL_C2), flammes, anneau, calice et pointes en or pâle lumineux
     *    #F4D489 (le calice de NOEL_C2), pétales #FFF9F1, bordure #9C3D5D
     *    (0,50 · 0,13). */
    val ROSE_C2_PISTES_4: List<Pair<String, RosacePalette>> by lazy {
        fun p(name: String, cross: String, border: String, ext: String, int: String, petal: String,
              flame: String, gold: String = "#E8BE72", crossEnd: String = gold): RosacePalette =
            c2Palette(name, cross, border, ext, int, petal, flame, lead = "#1E1418", light = 0.0, gold = gold)
                .copy(crossEnds = c(crossEnd), leadFine = c("#1E1418"), lightShadow = 0.0, unlitCross = true,
                    goldLight = 4.0, goldShadowHue = 0.0, glassTexture = 0.13)
        val h4 = ROSE_C2_PISTES_3.first { it.first.startsWith("H4") }
        val r5 = ROSE_C2_PISTES_1.first { it.first.startsWith("R5") }
        val p4 = p("Pétales rosés — C2 (étape 4)", "#912455", "#912455", "#CE718B", "#ECB2C0", "#FFF9F1", "#E8BE72")
        listOf(
            h4, r5,
            "P1-rose-de-lumiere" to p("Rose de lumière — C2 (étape 4)",
                "#C66A87", "#A0395D", "#B94E70", "#D98CA1", "#FFF9F1", "#E8BE72"),
            "P2-framboise-et-or" to p("Framboise et or — C2 (étape 4)",
                "#740D3F", "#740D3F", "#9E244F", "#BB456A", "#FFF9F1", "#E8BE72"),
            "P3-rose-nacre" to p("Rose nacre — C2 (étape 4)",
                "#F0C4C6", "#C97F96", "#D894A8", "#FEEBEB", "#FFFAF7", "#F4D392", gold = "#F4D392"),
            "P4-petales-roses" to p4.copy(symQualifiers = true,
                overrides = p4.overrides + mapOf("petal#in" to c("#FFF9F1"), "petal#out" to c("#FADBE1")),
                petalChecker = 3.0, petalCheckerAlternate = true),
            "P5-rose-profond-et-ivoire" to p("Rose profond et ivoire — C2 (étape 4)",
                "#FBE0E1", "#76183A", "#94234A", "#BB5172", "#FFF9F1", "#E8BE72"),
            "P6-or-et-rose-inverses" to p("Or et rose inversés — C2 (étape 4)",
                "#E8BE5A", "#9C3D5D", "#C06580", "#E8AABA", "#FFF9F1", "#F4D489", gold = "#F4D489", crossEnd = "#E8BE5A"))
    }

    /** Étape 5 (1er déc. 2026), d'après les rendus de l'étape 4. Avis de
     *  Laetitia : P2 la meilleure, mais effet « fleur de Noël » (pétales
     *  blancs) ; P5 déséquilibrée (croix et pétales trop loin du fond) ; P4 :
     *  idée bicolore intéressante, meilleure dans la C2 noire où le bas des
     *  pétales était proche du fond intérieur ; P6 clinquant, P1 bonbon et
     *  vieux rose, P3 niais. Écueils de la palette : vieux rose et rose
     *  bonbon (les roses de clarté moyenne, 0,55–0,72). Parmi les C2, deux
     *  claires seulement (mariale, Noël) : la rose devrait être claire.
     *  Pétales bicolores : symQualifiers, « petal#in » = pièces intérieures
     *  (près de la flamme), « petal#out » = pièces de la pointe ; identiques
     *  dans les quatre pétales. Valeurs OKLab (clarté · saturation · teinte).
     *  (1) Retouches demandées par Laetitia :
     *  - S1 : P2, pétales rose pâle #FADBE2 (0,92 · 0,035) et flammes en or
     *    pâle #F4D489 (anneau, calice, pointes : #E8BE72 de P2) ;
     *  - S2 : P5 rééquilibrée, croix rose #E89FB5 (0,78 · 0,09) au lieu
     *    d'ivoire, pétales rose pâle #F6CFD7 (0,89 · 0,045) ;
     *  - S3 : P4 bicolore « à la noire », sur fond clair (ni vieux rose ni
     *    bonbon) : croix et bordure #912455, fond extérieur #ECB2C0 (0,82),
     *    fond #F7D4DA (0,90), bas des pétales #F5CAD4 (0,88, proche du fond),
     *    pointes blanc rosé #FFF4F2 ; or champagne #E8BE5A.
     *  (2) Proposition de Claude :
     *  - S4 : P2, pointes des pétales rose très pâle #FADBE2, bas des pétales
     *    ivoire chaud rosé #FFF3EE (sans le damier, qui verdissait l'ivoire) ;
     *  - N5 (étape 3), en référence claire.
     *  (3) Transposition de la mariale (MARIAL_C2 : croix #24449E, bordure
     *  #4A78B8, fond extérieur #8EBCDA, fond #A8CDE5, pétales #7AA4DA,
     *  flammes #BCD5EE, plombs #262B33, lumière 20) :
     *  - M1 fidèle : mêmes clartés et saturations, teintes roses (sombres
     *    vers le framboise 350°, clairs vers 8–9°, comme l'écart de teinte de
     *    la mariale) : croix #841B58, bordure #AA5978, fond extérieur #DBA4AD,
     *    fond #E6BAC0, pétales #D1899F, flammes #ECC6CE, plombs #32282B ; tous
     *    les autres réglages de MARIAL_C2 (lumière 20, or #E7B64A) ;
     *  - M2 corrigée : bordure et pétales sortis de la zone du vieux rose,
     *    croix #7E164C, bordure #952858 (0,46 · 0,15), fond extérieur #E3ADB7,
     *    fond #EFC4CB, pétales #E696AE (0,76 · 0,10), flammes #FAE1E3 ;
     *    lumière 10 du haut sans ombre, texture 0,13, plombs #1E1418.
     *  (4) La plus belle C2 rose pâle, selon Claude (« aube de Gaudete ») :
     *  fond clair et lumineux, croix et bordure framboise profond #740D3F,
     *  fleur rose au cœur et blanche aux pointes, or champagne et calice or
     *  pâle comme NOEL_C2 (D5) :
     *  - Z1 : fond extérieur #F3B8C7 (0,84 · 0,07), fond #FBE0E4 (0,93),
     *    bas des pétales rose pivoine #EFA6BB (0,80 · 0,09), pointes #FDEBEC
     *    (0,955), flammes, anneau et pointes #E8BE5A, calice #F4D489 ;
     *  - Z2 : Z1 avec les pétales inversés (bas #FDEBEC, pointes #EFA6BB). */
    val ROSE_C2_PISTES_5: List<Pair<String, RosacePalette>> by lazy {
        fun base(name: String, cross: String, border: String, ext: String, int: String, petal: String,
                 flame: String, gold: String, crossEnd: String = gold): RosacePalette =
            c2Palette(name, cross, border, ext, int, petal, flame, lead = "#1E1418", light = 0.0, gold = gold)
                .copy(crossEnds = c(crossEnd), leadFine = c("#1E1418"), lightShadow = 0.0, unlitCross = true,
                    goldLight = 4.0, goldShadowHue = 0.0, glassTexture = 0.13)
        fun bicolore(p: RosacePalette, inner: String, tip: String) = p.copy(symQualifiers = true,
            overrides = p.overrides + mapOf("petal#in" to c(inner), "petal#out" to c(tip)))
        fun calice(p: RosacePalette, calyx: String) = p.copy(overrides = p.overrides + ("calyx" to c(calyx)))
        val n5 = ROSE_C2_PISTES_3.first { it.first.startsWith("N5") }
        val m2 = c2Palette("Mariale transposée en rose, corrigée — C2 (étape 5)",
            "#7E164C", "#952858", "#E3ADB7", "#EFC4CB", "#E696AE", "#FAE1E3", lead = "#1E1418", light = 10.0, gold = OR_SOUTENU)
            .copy(unlitCross = true, lightShadow = 0.0, lightSkew = 0.35, leadFine = c("#1E1418"), glassTexture = 0.13)
        val z = calice(base("Aube de Gaudete — C2 (étape 5)", "#740D3F", "#740D3F", "#F3B8C7", "#FBE0E4", "#EFA6BB",
            "#E8BE5A", "#E8BE5A"), "#F4D489")
        listOf(
            "S1-P2-petales-rose-pale-flammes-or-pale" to base("Framboise et or, pétales rose pâle — C2 (étape 5)",
                "#740D3F", "#740D3F", "#9E244F", "#BB456A", "#FADBE2", "#F4D489", "#E8BE72"),
            "S2-P5-reequilibree" to base("Rose profond, croix rose, pétales rose pâle — C2 (étape 5)",
                "#E89FB5", "#76183A", "#94234A", "#BB5172", "#F6CFD7", "#E8BE72", "#E8BE72"),
            "S3-P4-bicolore-fond-clair" to bicolore(base("Pétales bicolores, fond clair — C2 (étape 5)",
                "#912455", "#912455", "#ECB2C0", "#F7D4DA", "#F5CAD4", "#E8BE5A", "#E8BE5A"), "#F5CAD4", "#FFF4F2"),
            "S4-P2-pointes-rose-pale" to bicolore(base("Framboise et or, pointes rose pâle — C2 (étape 5)",
                "#740D3F", "#740D3F", "#9E244F", "#BB456A", "#FFF3EE", "#E8BE72", "#E8BE72"), "#FFF3EE", "#FADBE2"),
            n5,
            "M1-mariale-transposee-fidele" to c2Palette("Mariale transposée en rose, fidèle — C2 (étape 5)",
                "#841B58", "#AA5978", "#DBA4AD", "#E6BAC0", "#D1899F", "#ECC6CE", lead = "#32282B", light = 20.0, gold = OR_SOUTENU),
            "M2-mariale-transposee-corrigee" to m2,
            "Z1-aube-de-gaudete" to bicolore(z, "#EFA6BB", "#FDEBEC"),
            "Z2-aube-de-gaudete-petales-inverses" to bicolore(z.copy(name = "Aube de Gaudete, pétales inversés — C2 (étape 5)"),
                "#FDEBEC", "#EFA6BB"))
    }

    /** Étape 6 (1er déc. 2026), brief de l'autre IA : quatre directions
     *  claires, Z1b, M2b, Z3, Z4. Réglages communs (règles du brief) : aucune
     *  lumière directionnelle, texture du verre 0,13, plombs #292329 (brun
     *  presque noir, 0,27 ; ceux de l'étape 5 : #1E1418, 0,21), hostie ivoire
     *  #F2E8CE commune aux C2. Contrainte de la géométrie : chaque pétale n'a
     *  que deux positions radiales (deux pièces au cœur, deux vers la pointe),
     *  plus un petit triangle à la pointe (gold@petalTip, 0,3 %) ; les
     *  dégradés en trois tons du brief deviennent : cœur = ton 1, pièces de
     *  la pointe = ton 2, triangle de la pointe = ton 3 (ivoire), sauf M2b
     *  (ton 3 sur les flammes, voir plus bas). Les huit pièces du calice sont
     *  à la même distance angulaire des bras : une alternance ivoire / or
     *  n'y serait pas symétrique (miroir), d'où un calice uni. Valeurs OKLab :
     *  - Z1b : croix et bordure #922B55 (0,46 · 0,14 ; Z1 : #740D3F, 0,37),
     *    fond extérieur #F4C4D0 (0,87), fond #FBE9ED (0,95), pétales cœur
     *    #F0AFC1 (0,82), pointes #F6D0D9 (0,89), triangle ivoire #FFF9EF,
     *    flammes, anneau et extrémités #E8BE5A, calice #F4D489 (ceux de Z1) ;
     *  - M2b : croix #922B55, bordure #952858 (celle de M2, de même valeur
     *    que la nouvelle croix : une bordure plus claire tomberait dans la
     *    zone du vieux rose), fond extérieur #F5D5DC (0,90), fond #FFF0F1
     *    (0,97), pétales cœur #E99CB4 (0,78), pointes #F3C1CF (0,86),
     *    flammes rose très pâle #FBE5EA (0,94 : troisième ton du brief, comme
     *    les flammes pâles de la mariale), anneau, calice, triangles et
     *    extrémités en or champagne #E8BE5A (« accents champagne » ; M2 n'en
     *    avait qu'à l'anneau) ;
     *  - Z3 : croix et bordure #982B58 (0,47 · 0,15), fond extérieur #F7DDE3
     *    (0,92), fond #FFF0F1 (0,97), pétales cœur #EFA5BA (0,80), pointes
     *    #F5C4D0 (0,87), triangle ivoire #FFFBF4, flammes et extrémités or
     *    #E9BC57 (« accents plus soutenus »), anneau et calice ivoire
     *    champagne #F5E5C5 ;
     *  - Z4 : croix #A43D68 (0,52 · 0,14), bordure ivoire champagne #F3E4C8,
     *    fond extérieur #F3D0D9 (0,89), fond #FBE9EC (0,95), pétales cœur
     *    #F2BCCA (0,85), pointes #F8DDE3 (0,92), triangle ivoire #FFFDF8,
     *    flammes et extrémités #E9BC57, anneau champagne clair #F4DDAE,
     *    calice or pâle #EED394. Le « verre nacré » du brief (variations de
     *    clarté d'une pièce à l'autre) n'est pas appliqué : le moteur ne sait
     *    le faire qu'au hasard, pièce par pièce (pieceVariation, ou
     *    l'opalescence du verre), ce qui touche aussi les flammes et le
     *    calice et donne un placement aléatoire. */
    val ROSE_C2_PISTES_6: List<Pair<String, RosacePalette>> by lazy {
        fun base(name: String, cross: String, border: String, ext: String, int: String, inner: String, tip: String,
                 flame: String, ring: String, calyx: String, petalTip: String, crossEnd: String): RosacePalette {
            val p = c2Palette(name, cross, border, ext, int, inner, flame, lead = "#292329", light = 0.0, gold = ring)
            return p.copy(crossEnds = c(crossEnd), leadFine = c("#292329"), lightShadow = 0.0, unlitCross = true,
                goldLight = 4.0, goldShadowHue = 0.0, glassTexture = 0.13, symQualifiers = true,
                overrides = p.overrides + mapOf("petal#in" to c(inner), "petal#out" to c(tip),
                    "calyx" to c(calyx), "petalTip" to c(petalTip)))
        }
        listOf(
            "Z1b-aube-de-gaudete-raffinee" to base("Aube de Gaudete raffinée — C2 (étape 6)",
                "#922B55", "#922B55", "#F4C4D0", "#FBE9ED", "#F0AFC1", "#F6D0D9",
                "#E8BE5A", "#E8BE5A", "#F4D489", "#FFF9EF", "#E8BE5A"),
            "M2b-mariale-rose-epanouissante" to base("Mariale rose épanouissante — C2 (étape 6)",
                "#922B55", "#952858", "#F5D5DC", "#FFF0F1", "#E99CB4", "#F3C1CF",
                "#FBE5EA", "#E8BE5A", "#E8BE5A", "#E8BE5A", "#E8BE5A"),
            "Z3-floraison-de-gaudete" to base("Floraison de Gaudete — C2 (étape 6)",
                "#982B58", "#982B58", "#F7DDE3", "#FFF0F1", "#EFA5BA", "#F5C4D0",
                "#E9BC57", "#F5E5C5", "#F5E5C5", "#FFFBF4", "#E9BC57"),
            "Z4-aube-nacree" to base("Aube nacrée — C2 (étape 6)",
                "#A43D68", "#F3E4C8", "#F3D0D9", "#FBE9EC", "#F2BCCA", "#F8DDE3",
                "#E9BC57", "#F4DDAE", "#EED394", "#FFFDF8", "#E9BC57"))
    }

    /** Étape 7 (1er déc. 2026), d'après l'avis de Laetitia sur l'étape 6 :
     *  l'or des flammes ne va pas au contact du rose des pétales (Z1b, Z3) ;
     *  M2b préférée, grâce à ses flammes rose très pâle (lecture plus
     *  florale, ni vieux rose ni bonbon) : pétales et fond extérieur à
     *  éclaircir pour que les pétales ressortent ; centre de Z1b le plus beau
     *  (anneau #E8BE5A, calice #F4D489) ; centre de Z3 raté (anneau et calice
     *  ivoire de même valeur que l'hostie) ; bordure or pâle de Z4 fade ;
     *  croix de Z1 (#740D3F) appréciée. Réglages communs : ceux de l'étape 6.
     *  - M2c : M2b, pétales cœur #EFAAC0 (0,81 · 0,085 ; M2b : 0,78),
     *    pointes #F6CDD7 (0,885 ; 0,86), fond extérieur #F9E3E8 (0,935 ;
     *    0,90) ; le reste inchangé (croix #922B55, bordure #952858, fond
     *    #FFF0F1, flammes #FBE5EA, anneau, calice, triangles et extrémités
     *    #E8BE5A) ;
     *  - Z5 : fleur et fonds de Z3 (pétales #EFA5BA / #F5C4D0, triangle
     *    ivoire #FFFBF4, fonds #F7DDE3 / #FFF0F1), centre de Z1b (anneau
     *    #E8BE5A, calice #F4D489), flammes rose très pâle #FBE5EA de M2b,
     *    croix et bordure #982B58, extrémités #E8BE5A ;
     *  - Z5b : Z5 avec la croix et la bordure de Z1, #740D3F. */
    val ROSE_C2_PISTES_7: List<Pair<String, RosacePalette>> by lazy {
        fun base(name: String, cross: String, border: String, ext: String, int: String, inner: String, tip: String,
                 flame: String, ring: String, calyx: String, petalTip: String, crossEnd: String): RosacePalette {
            val p = c2Palette(name, cross, border, ext, int, inner, flame, lead = "#292329", light = 0.0, gold = ring)
            return p.copy(crossEnds = c(crossEnd), leadFine = c("#292329"), lightShadow = 0.0, unlitCross = true,
                goldLight = 4.0, goldShadowHue = 0.0, glassTexture = 0.13, symQualifiers = true,
                overrides = p.overrides + mapOf("petal#in" to c(inner), "petal#out" to c(tip),
                    "calyx" to c(calyx), "petalTip" to c(petalTip)))
        }
        listOf(
            "M2c-mariale-rose-eclaircie" to base("Mariale rose éclaircie — C2 (étape 7)",
                "#922B55", "#952858", "#F9E3E8", "#FFF0F1", "#EFAAC0", "#F6CDD7",
                "#FBE5EA", "#E8BE5A", "#E8BE5A", "#E8BE5A", "#E8BE5A"),
            "Z5-floraison-centre-Z1b-flammes-rose-pale" to base("Floraison, centre de Z1b, flammes rose pâle — C2 (étape 7)",
                "#982B58", "#982B58", "#F7DDE3", "#FFF0F1", "#EFA5BA", "#F5C4D0",
                "#FBE5EA", "#E8BE5A", "#F4D489", "#FFFBF4", "#E8BE5A"),
            "Z5b-Z5-croix-de-Z1" to base("Floraison, croix de Z1 — C2 (étape 7)",
                "#740D3F", "#740D3F", "#F7DDE3", "#FFF0F1", "#EFA5BA", "#F5C4D0",
                "#FBE5EA", "#E8BE5A", "#F4D489", "#FFFBF4", "#E8BE5A"))
    }

    /** Étape 8 (2 déc. 2026), brief de l'autre IA (versions A à F) et idée de
     *  Laetitia : le calice fait la transition entre l'anneau doré et la
     *  flamme rose, d'où des calices « or rose ». Réglages communs : ceux de
     *  l'étape 6 (pas de lumière, texture 0,13, plombs #292329, hostie
     *  #F2E8CE) ; flammes rose très pâle #FBE5EA partout. Valeurs OKLab :
     *  - A : M2b améliorée (centre de M2b, tout en or #E8BE5A) : pétales cœur
     *    #ECA7BC (0,80 ; M2b 0,78), pointes #F2C7D2 (0,87 ; 0,86), fond
     *    extérieur #F9E8EB (0,945 ; 0,90), soit 0,075 d'écart entre pointes et
     *    fond ; croix #922B55, bordure #952858, fond #FFF0F1 ;
     *  - B1 à B3 : M2c, seul le calice change (or soutenu #E8BE5A dans M2c) :
     *    B1 ivoire doré #F2DDB3 (0,905) ; B2 or rose #EEBB99 (0,83 · 0,075,
     *    teinte 55°) ; B3 or rose pâle #F5CEBD (0,88 · 0,05, teinte 45°) ;
     *  - C, D, E, E2 : Z5b avec le fond extérieur de M2c #F9E3E8 (0,935 ;
     *    Z5b : #F7DDE3, 0,92) pour détacher les pointes des pétales ; seule
     *    la croix (et la bordure, de la même teinte, comme dans Z5 et Z5b)
     *    change : C #740D3F (0,37 · 0,14) ; D #982B58 (0,47 · 0,15) ; E
     *    #85304F (0,44 · 0,12, valeur du brief : moins saturée que les deux
     *    autres, donc pas tout à fait intermédiaire) ; E2 #861D4B (0,42 ·
     *    0,145, intermédiaire en clarté et en saturation) ;
     *  - F : Z4 corrigée, bordure rose un peu plus soutenue que le fond
     *    extérieur #ECB6C5 (0,83 ; fond 0,89) au lieu de l'ivoire #F3E4C8,
     *    flammes rose très pâle au lieu d'or, centre de Z1b (anneau #E8BE5A,
     *    calice #F4D489, extrémités #E8BE5A) ; le reste de Z4. */
    val ROSE_C2_PISTES_8: List<Pair<String, RosacePalette>> by lazy {
        fun base(name: String, cross: String, border: String, ext: String, int: String, inner: String, tip: String,
                 flame: String, ring: String, calyx: String, petalTip: String, crossEnd: String): RosacePalette {
            val p = c2Palette(name, cross, border, ext, int, inner, flame, lead = "#292329", light = 0.0, gold = ring)
            return p.copy(crossEnds = c(crossEnd), leadFine = c("#292329"), lightShadow = 0.0, unlitCross = true,
                goldLight = 4.0, goldShadowHue = 0.0, glassTexture = 0.13, symQualifiers = true,
                overrides = p.overrides + mapOf("petal#in" to c(inner), "petal#out" to c(tip),
                    "calyx" to c(calyx), "petalTip" to c(petalTip)))
        }
        fun m2c(name: String, calyx: String) = base(name, "#922B55", "#952858", "#F9E3E8", "#FFF0F1", "#EFAAC0", "#F6CDD7",
            "#FBE5EA", "#E8BE5A", calyx, "#E8BE5A", "#E8BE5A")
        fun z5(name: String, cross: String) = base(name, cross, cross, "#F9E3E8", "#FFF0F1", "#EFA5BA", "#F5C4D0",
            "#FBE5EA", "#E8BE5A", "#F4D489", "#FFFBF4", "#E8BE5A")
        listOf(
            "A-M2b-amelioree" to base("M2b améliorée — C2 (étape 8)",
                "#922B55", "#952858", "#F9E8EB", "#FFF0F1", "#ECA7BC", "#F2C7D2",
                "#FBE5EA", "#E8BE5A", "#E8BE5A", "#E8BE5A", "#E8BE5A"),
            "B1-M2c-calice-ivoire-dore" to m2c("M2c, calice ivoire doré — C2 (étape 8)", "#F2DDB3"),
            "B2-M2c-calice-or-rose" to m2c("M2c, calice or rose — C2 (étape 8)", "#EEBB99"),
            "B3-M2c-calice-or-rose-pale" to m2c("M2c, calice or rose pâle — C2 (étape 8)", "#F5CEBD"),
            "C-croix-grenat-740D3F" to z5("Fleur rose, croix grenat — C2 (étape 8)", "#740D3F"),
            "D-croix-framboise-982B58" to z5("Fleur rose, croix framboise — C2 (étape 8)", "#982B58"),
            "E-croix-85304F" to z5("Fleur rose, croix #85304F — C2 (étape 8)", "#85304F"),
            "E2-croix-intermediaire-861D4B" to z5("Fleur rose, croix intermédiaire — C2 (étape 8)", "#861D4B"),
            "F-Z4-corrigee" to base("Aube nacrée corrigée — C2 (étape 8)",
                "#A43D68", "#ECB6C5", "#F3D0D9", "#FBE9EC", "#F2BCCA", "#F8DDE3",
                "#FBE5EA", "#E8BE5A", "#F4D489", "#FFFDF8", "#E8BE5A"))
    }

    /** Étape 9 (2 déc. 2026), d'après l'avis de Laetitia sur l'étape 8 : or
     *  rose saumon (B2, B3 écartés) ; calice or pâle #F4D489 apprécié ;
     *  triangles des pointes des pétales (contre la bordure) dorés plutôt
     *  qu'ivoire ; croix D un peu vieillotte, E éteinte, E2 peut-être un peu
     *  vieillotte, C préférée ; essayer la bordure claire de F avec la croix de
     *  C, pour moins de grenat. Base : C de l'étape 8 (fonds #F9E3E8 /
     *  #FFF0F1, pétales #EFA5BA / #F5C4D0, flammes #FBE5EA, anneau #E8BE5A,
     *  calice #F4D489, extrémités #E8BE5A, croix #740D3F), triangles des
     *  pointes en or #E8BE5A :
     *  - G0 : bordure #740D3F (comme la croix), témoin ;
     *  - G1 : bordure rose clair de F #ECB6C5 (0,83 · 0,065) ;
     *  - G2 : bordure rose un ton plus soutenu #E5A1B5 (0,78 · 0,085), pour un
     *    cadre un peu plus tenu que G1. */
    val ROSE_C2_PISTES_9: List<Pair<String, RosacePalette>> by lazy {
        fun g(name: String, border: String): RosacePalette {
            val p = c2Palette(name, "#740D3F", border, "#F9E3E8", "#FFF0F1", "#EFA5BA", "#FBE5EA",
                lead = "#292329", light = 0.0, gold = "#E8BE5A")
            return p.copy(crossEnds = c("#E8BE5A"), leadFine = c("#292329"), lightShadow = 0.0, unlitCross = true,
                goldLight = 4.0, goldShadowHue = 0.0, glassTexture = 0.13, symQualifiers = true,
                overrides = p.overrides + mapOf("petal#in" to c("#EFA5BA"), "petal#out" to c("#F5C4D0"),
                    "calyx" to c("#F4D489"), "petalTip" to c("#E8BE5A")))
        }
        listOf(
            "G0-croix-et-bordure-grenat-pointes-or" to g("Croix et bordure grenat, pointes dorées — C2 (étape 9)", "#740D3F"),
            "G1-bordure-rose-clair" to g("Croix grenat, bordure rose clair — C2 (étape 9)", "#ECB6C5"),
            "G2-bordure-rose-soutenu" to g("Croix grenat, bordure rose plus soutenu — C2 (étape 9)", "#E5A1B5"))
    }

    /** Étape 10 (2 déc. 2026). Avis de Laetitia sur l'étape 9 : G0 belle (elle
     *  adore ce grenat) mais peut-être austère ; G1 encore trop sucrée ; G2
     *  rose bonbon. Constat de Claude : dans les C2 validées, la bordure est à
     *  mi-chemin (en clarté) entre la croix et le fond extérieur ; pour la
     *  rose, ce mi-chemin (0,60 à 0,65) tombe dans la zone du vieux rose et du
     *  bonbon. Proposition de Laetitia : même écart de clarté entre la bordure
     *  et le fond extérieur qu'entre le fond extérieur et le fond intérieur
     *  (fond #FFF0F1, 0,967 ; fond extérieur #F9E3E8, 0,935 : écart 0,032).
     *  Base : G0 (croix #740D3F, pointes dorées, calice #F4D489).
     *  - K1 : bordure #F4D6DD (0,903 · 0,034), un écart ;
     *  - K2 : bordure #EEC9D3 (0,871 · 0,043), deux écarts, pour un cadre un
     *    peu plus présent. */
    val ROSE_C2_PISTES_10: List<Pair<String, RosacePalette>> by lazy {
        val base = ROSE_C2_PISTES_9.first().second
        listOf(
            "K1-bordure-un-ecart" to base.copy(name = "Croix grenat, bordure à un écart — C2 (étape 10)", deepBig = c("#F4D6DD")),
            "K2-bordure-deux-ecarts" to base.copy(name = "Croix grenat, bordure à deux écarts — C2 (étape 10)", deepBig = c("#EEC9D3")))
    }

    // ROSE LAETARE / GAUDETE — C2 VALIDÉE le 2 déc. 2026 (rendu G0 de
    // l'étape 9, après dix étapes ; listes ROSE_C2_PISTES_1 à _10).
    /** Rose, C2 « Croix fleurie » (G0) : fond clair, fleur rose, croix et
     *  bordure grenat. Croix et bordure #740D3F (0,37 · 0,14), fond extérieur
     *  #F9E3E8 (0,935), fond intérieur #FFF0F1 (0,967), pétales cœur #EFA5BA
     *  (0,80), pointes #F5C4D0 (0,87), flammes rose très pâle #FBE5EA (l'or ne
     *  touche pas le rose des pétales), anneau, extrémités des bras et
     *  triangles des pointes or #E8BE5A, calice or pâle #F4D489, hostie
     *  #F2E8CE ; aucune lumière directionnelle, texture du verre 0,13, plombs
     *  #292329. */
    val ROSE_C2: RosacePalette by lazy {
        val p = c2Palette("Rose Laetare / Gaudete — C2", "#740D3F", "#740D3F", "#F9E3E8", "#FFF0F1", "#EFA5BA", "#FBE5EA",
            lead = "#292329", light = 0.0, gold = "#E8BE5A")
        p.copy(crossEnds = c("#E8BE5A"), leadFine = c("#292329"), lightShadow = 0.0, unlitCross = true,
            goldLight = 4.0, goldShadowHue = 0.0, glassTexture = 0.13, symQualifiers = true,
            overrides = p.overrides + mapOf("petal#in" to c("#EFA5BA"), "petal#out" to c("#F5C4D0"),
                "calyx" to c("#F4D489"), "petalTip" to c("#E8BE5A")))
    }

    /** Rose A, B1, B2 — étape 1 (2 déc. 2026). Même méthode que le violet
     *  royal (30 nov.) : répartition rouge du 4 nov. transposée teinte par
     *  teinte (depuisRouge), puis zones réattribuées sur une échelle de roses
     *  d'une seule famille (teintes 358° à 8°), au moins 0,06 de clarté entre
     *  deux crans, 9 à 10 roses par rosace, aucune alternance aléatoire ni
     *  verre vivant. Différences avec le violet, tirées de la C2 :
     *  - l'échelle saute la zone 0,55–0,75 (vieux rose ou bonbon) : quatre
     *    roses clairs et six grenats/framboises ;
     *  - comme la C2 (fond clair, croix et cadre grenat), les ouvertures
     *    (lancettes, amandes, branches) sont claires et les encadrements
     *    (écoinçons, lunules, anneaux, couronnes, bordure) grenat ;
     *  - l'or n'est serti que dans le grenat (contour des amandes de B1 en
     *    grenat, non plus en or chaud).
     *  Échelle (clarté OKLab · saturation) : L96 #FFEDEF (0,96), L90 #F7D4DA
     *  (0,90), L84 #F0B9C7 (0,84), L78 #E89FB5 (0,78 · 0,09) ; D52 #A93B65
     *  (0,52 · 0,15), D46 #952756, D40 #7F1547, D34 #690438, D28 #4F0329,
     *  D23 #3A021D (0,23). Or #E8BE5A (celui de la C2), or chaud #DBA325,
     *  ivoire #F2E8CE ; plombs #12080C (plus sombres que le verre le plus
     *  sombre) ; lumière 10 du haut, bas non assombri, bordure sans lumière,
     *  or modelé 4. */
    private val rosesLaetare = listOf("#3A021D", "#4F0329", "#690438", "#7F1547", "#952756", "#A93B65",
        "#F0B9C7", "#E89FB5", "#DBA325", "#E8BE5A", "#F2E8CE", "#F3EBDC")
    private val roseEchelle = mapOf("L96" to "#FFEDEF", "L90" to "#F7D4DA", "L84" to "#F0B9C7", "L78" to "#E89FB5",
        "D52" to "#A93B65", "D46" to "#952756", "D40" to "#7F1547", "D34" to "#690438", "D28" to "#4F0329", "D23" to "#3A021D")
    private fun r(k: String) = c(roseEchelle.getValue(k))
    private fun roseOf(p: RosacePalette, name: String) = depuisRouge(p, name, rosesLaetare)
        .copy(stone = c("#D9DAD6"), lightAmount = 10.0, lightShadow = 0.0, lead = c("#12080C"), leadFine = c("#12080C"),
            goldLight = 4.0, goldShadowHue = 0.0, unlitBorder = true, varyBorder = false)

    /** Étape 1 : A, B1, B2, une version chacune.
     *  - A (10 roses) : cœur ivoire ; lobes du centre L84, anneau D34 ;
     *    petites lancettes de l'oculus L90 ; lancettes intermédiaires L90 /
     *    L84 ; petits écoinçons intérieurs D52 ; écoinçons d'arc D46 ; grands
     *    écoinçons D40 ; grandes lancettes pied L96, milieu L90, tête L78 ;
     *    lunules D28 (trèfles intérieurs en or, sertis dans le grenat) ;
     *    trèfles extérieurs D28 et non plus en or chaud : ils touchent le rose
     *    clair des lancettes ; bordure D23.
     *  - B1 (9 roses) : grandes amandes L90 (ombre L84) et L78, avec
     *    l'alternance « axe » du violet ; contour des amandes D28 ; fond D46 ;
     *    petites amandes D34 ; couronne pied D52, milieu D40, accolade D28 ;
     *    bordure D23 ; médaillon or et ivoire.
     *  - B2 (9 roses) : branches de l'étoile L90 (côté lumière) / L78, demi-
     *    branches L84 / L78, petits triangles L96 ; fond entre les branches
     *    D28, anneau du médaillon D23, fond autour de l'étoile D34 ; couronne
     *    comme B1 ; bordure D23 ; lumière propre de l'étoile 10. */
    val ROSE_ABX_PISTES_1: List<Triple<String, String, RosacePalette>> by lazy {
        val a = roseOf(ROUGE_A_4NOV, "Rose Laetare — A (étape 1)").copy(
            overrides = mapOf("oculus.oc_in" to r("L84"), "oculus.oc_out" to r("D34"), "oc_lancet" to r("L90"),
                "spandrel1.inner" to r("D52"), "sub_lancet.field0" to r("L90"), "sub_lancet.field1" to r("L84"),
                "arch_spandrel" to r("D46"), "head_lune" to r("D28"), "spandrel1.outer" to r("D40"),
                "lancet2.inner" to r("L96"), "lancet2.middle" to r("L90"), "lancet2.head" to r("L78"),
                "spandrel2" to r("D23"), "h2_core" to r("D28")))
        val b1base = roseOf(ROUGE_B1_4NOV, "Rose Laetare — B1 (étape 1)")
        val b1 = b1base.copy(middle = r("D28") to b1base.middle.second, deepBig = r("D23"), accent = r("D46"),
            overrides = b1base.overrides + mapOf("almondA" to r("L90"), "almondAShade" to r("L84"), "almondB" to r("L78"),
                "almondA#axis" to r("L78"), "almondAShade#axis" to r("L78"), "almondB#axis" to r("L90"), "small" to r("D34"),
                "footA" to r("D52"), "footB" to r("D52"), "middleA" to r("D40"), "middleB" to r("D40"),
                "ogeeA" to r("D28"), "ogeeB" to r("D28")))
        val b2base = roseOf(ROUGE_B2_4NOV, "Rose Laetare — B2 (étape 1)")
        val b2 = b2base.copy(middle = b2base.middle.first to r("D28"), centre = b2base.centre.first to r("D23"),
            deepBig = r("D23"), accent = r("D34"), starLight = 10.0,
            overrides = b2base.overrides + mapOf("branchA" to r("L84"), "branchB" to r("L78"),
                "branchAxis" to r("L90"), "branchAxisShade" to r("L78"), "branchRoot" to r("L96"),
                "footA" to r("D52"), "footB" to r("D52"), "middleA" to r("D40"), "middleB" to r("D40"),
                "ogeeA" to r("D28"), "ogeeB" to r("D28")))
        listOf(Triple("ROSE_A-etape1", "A", a), Triple("ROSE_B1-etape1", "B1", b1), Triple("ROSE_B2-etape1", "B2", b2))
    }

    /** Étape 2 (2 déc. 2026), d'après l'avis de Laetitia : A « très laide »
     *  (grandes lancettes presque blanches, trèfles sombres en taches) ; B1
     *  déjà très belle ; essayer pour B1 et B2 une version lumineuse, comme la
     *  bleue (clarté moyenne pondérée : bleue 0,60, violette 0,42, rose étape
     *  1 0,43), et une version pâle, accordée à la C2 ; écart moindre entre
     *  les deux teintes des branches de B2. Couleurs de la C2 reprises pour
     *  les versions pâles : #FFF0F1, #F9E3E8, #FBE5EA, #F5C4D0, #EFA5BA,
     *  grenat #740D3F. L'or reste serti dans le grenat ou la framboise
     *  (vérifié : aucun contact or / rose clair). Mêmes réglages que l'étape 1.
     *  - A-a « couronne » : grandes lancettes comme la couronne de B1 (pied
     *    D52, milieu D40, tête D28, trèfles extérieurs en or chaud sertis),
     *    centre et lancettes intermédiaires clairs ;
     *  - A-b « lumineuse », d'après la bleue : lancettes pied L84, milieu et
     *    tête D46, bordure D46 (une seule teinte, comme la couronne de la
     *    bleue), écoinçons D52 / D40, centre très clair ;
     *  - A-c « pâle », accordée à la C2 : lancettes #F5C4D0 / #EFA5BA, tête
     *    D52, trèfles extérieurs rose très pâle #FBE5EA (en or, ils
     *    toucheraient le rose des lancettes), trèfles intérieurs en or sertis
     *    dans les lunules grenat, encadrements et bordure grenat #740D3F ;
     *  - B1-L « lumineuse » : amandes L96 / L90 / L78, contour L90, petites
     *    amandes en or (comme la bleue), fond D52, couronne pied L84, milieu
     *    L78, accolade D46, bordure D34 ;
     *  - B1-P « pâle » : fond #F9E3E8, amandes #F5C4D0 / #EFA5BA / #E89FB5,
     *    contour et petites amandes grenat #740D3F, couronne #F5C4D0 /
     *    #EFA5BA / D52, bordure #740D3F ;
     *  - B2-L : fond entre les branches L96, branches L84 / L78 (écart 0,06
     *    au lieu de 0,12), petits triangles L90, anneau du médaillon L90, fond
     *    autour de l'étoile D52, couronne et bordure comme B1-L ;
     *  - B2-P : fond entre les branches #FFF0F1, autour de l'étoile #F9E3E8,
     *    branches #F5C4D0 / #EFA5BA (écart 0,067), petits triangles #FBE5EA,
     *    anneau du médaillon #740D3F, couronne et bordure comme B1-P. */
    val ROSE_ABX_PISTES_2: List<Triple<String, String, RosacePalette>> by lazy {
        val g = c("#740D3F"); val f1 = c("#FFF0F1"); val f2 = c("#F9E3E8"); val fl = c("#FBE5EA")
        val p1 = c("#F5C4D0"); val p2 = c("#EFA5BA"); val p3 = c("#E89FB5")
        fun a(nom: String, o: Map<String, ColorRGBa>) = roseOf(ROUGE_A_4NOV, nom).copy(overrides = o)
        val aa = a("Rose Laetare — A couronne (étape 2)", mapOf("oculus.oc_in" to r("L84"), "oculus.oc_out" to r("D34"),
            "oc_lancet" to r("L90"), "spandrel1.inner" to r("D52"), "sub_lancet.field0" to r("L90"), "sub_lancet.field1" to r("L84"),
            "arch_spandrel" to r("D46"), "head_lune" to r("D23"), "spandrel1.outer" to r("D34"),
            "lancet2.inner" to r("D52"), "lancet2.middle" to r("D40"), "lancet2.head" to r("D28"),
            "spandrel2" to r("D23"), "h2_core" to c("#DBA325")))
        val ab = a("Rose Laetare — A lumineuse (étape 2)", mapOf("oculus.oc_in" to r("L96"), "oculus.oc_out" to r("D52"),
            "oc_lancet" to r("L90"), "spandrel1.inner" to r("D46"), "sub_lancet.field0" to r("L90"), "sub_lancet.field1" to r("L78"),
            "arch_spandrel" to r("D52"), "head_lune" to r("D28"), "spandrel1.outer" to r("D40"),
            "lancet2.inner" to r("L84"), "lancet2.middle" to r("D46"), "lancet2.head" to r("D46"),
            "spandrel2" to r("D46"), "h2_core" to c("#DBA325")))
        val ac = a("Rose Laetare — A pâle (étape 2)", mapOf("oculus.oc_in" to p2, "oculus.oc_out" to g,
            "oc_lancet" to fl, "spandrel1.inner" to r("D52"), "sub_lancet.field0" to f1, "sub_lancet.field1" to p1,
            "arch_spandrel" to g, "head_lune" to g, "spandrel1.outer" to r("D34"),
            "lancet2.inner" to p1, "lancet2.middle" to p2, "lancet2.head" to r("D52"),
            "spandrel2" to g, "h2_core" to fl))
        fun b1(nom: String, contour: ColorRGBa, acc: ColorRGBa, border: ColorRGBa, o: Map<String, ColorRGBa>): RosacePalette {
            val base = roseOf(ROUGE_B1_4NOV, nom)
            return base.copy(middle = contour to base.middle.second, deepBig = border, accent = acc, overrides = base.overrides + o)
        }
        val b1l = b1("Rose Laetare — B1 lumineuse (étape 2)", r("L90"), r("D52"), r("D34"), mapOf(
            "almondA" to r("L96"), "almondAShade" to r("L90"), "almondB" to r("L78"),
            "almondA#axis" to r("L78"), "almondAShade#axis" to r("L78"), "almondB#axis" to r("L96"), "small" to c("#E8BE5A"),
            "footA" to r("L84"), "footB" to r("L84"), "middleA" to r("L78"), "middleB" to r("L78"), "ogeeA" to r("D46"), "ogeeB" to r("D46")))
        val b1p = b1("Rose Laetare — B1 pâle (étape 2)", g, f2, g, mapOf(
            "almondA" to p1, "almondAShade" to p2, "almondB" to p3,
            "almondA#axis" to p3, "almondAShade#axis" to p3, "almondB#axis" to p1, "small" to g,
            "footA" to p1, "footB" to p1, "middleA" to p2, "middleB" to p2, "ogeeA" to r("D52"), "ogeeB" to r("D52")))
        fun b2(nom: String, between: ColorRGBa, ring: ColorRGBa, acc: ColorRGBa, border: ColorRGBa, o: Map<String, ColorRGBa>): RosacePalette {
            val base = roseOf(ROUGE_B2_4NOV, nom)
            return base.copy(middle = base.middle.first to between, centre = base.centre.first to ring, deepBig = border, accent = acc,
                starLight = 10.0, overrides = base.overrides + o)
        }
        val b2l = b2("Rose Laetare — B2 lumineuse (étape 2)", r("L96"), r("L90"), r("D52"), r("D34"), mapOf(
            "branchA" to r("L84"), "branchB" to r("L78"), "branchAxis" to r("L84"), "branchAxisShade" to r("L78"), "branchRoot" to r("L90"),
            "footA" to r("L84"), "footB" to r("L84"), "middleA" to r("L78"), "middleB" to r("L78"), "ogeeA" to r("D46"), "ogeeB" to r("D46")))
        val b2p = b2("Rose Laetare — B2 pâle (étape 2)", f1, g, f2, g, mapOf(
            "branchA" to p1, "branchB" to p2, "branchAxis" to p1, "branchAxisShade" to p2, "branchRoot" to fl,
            "footA" to p1, "footB" to p1, "middleA" to p2, "middleB" to p2, "ogeeA" to r("D52"), "ogeeB" to r("D52")))
        listOf(Triple("ROSE_A-a-couronne", "A", aa), Triple("ROSE_A-b-lumineuse", "A", ab), Triple("ROSE_A-c-pale", "A", ac),
            Triple("ROSE_B1-L-lumineuse", "B1", b1l), Triple("ROSE_B1-P-pale", "B1", b1p),
            Triple("ROSE_B2-L-lumineuse", "B2", b2l), Triple("ROSE_B2-P-pale", "B2", b2p))
    }

    /** Rose Laetare pour A, B1 et B2, étape 3 (2 déc. 2026, brief de l'autre IA
     *  révisé d'après l'étape 2, puis avis de Laetitia sur l'aperçu à plat) :
     *  neuf versions, trois par rosace (A-d, B1-C, B2-C de référence).
     *  Règles communes : aucune lumière directionnelle (ni sur le verre, ni sur
     *  l'étoile, ni sur l'or) ; roses clairs de la C2 (#FFF0F1, #F9E3E8,
     *  #F5C4D0, #EFA5BA, #E89FB5), grenat #740D3F, framboise #952756 ; or
     *  #E8BE5A et or pâle #F4D489 seulement sertis dans le grenat ou contre
     *  l'ivoire ; une seule teinte par lancette dans A.
     *  Avis de Laetitia sur le premier jet : écoinçons du bord de A en grenat =
     *  « napperon découpé » (d'où un bord clair) ; centre de A trop
     *  « pâquerette » (rayons et couronne de l'oculus rapprochés, oculus grenat
     *  dans A-d) ; branches de B2 et moitiés des grandes amandes de B1 à
     *  nouveau de deux teintes ; fonds #EFA5BA et #DD7B9B de B1 « rose bonbon »
     *  (B1-C : framboise ; B1-E : #F9E3E8 sans lumière, pour vérifier si le
     *  « blanc sale » de l'étape 2 venait de la lumière directionnelle).
     *  Deux tons des branches de B2 : comme à l'étape 2, « branchAxis » (moitié
     *  haut droit de l'étoile) et « branchAxisShade » (moitié bas gauche). */
    val ROSE_ABX_PISTES_3: List<Triple<String, String, RosacePalette>> by lazy {
        val g = c("#740D3F"); val f1 = c("#FFF0F1"); val f2 = c("#F9E3E8"); val p1 = c("#F5C4D0"); val p2 = c("#EFA5BA")
        val gold = c("#E8BE5A"); val goldPale = c("#F4D489"); val ivory = c("#F2E8CE")
        val d46 = c("#952756"); val m70 = c("#DD7B9B")
        fun sansLumiere(p: RosacePalette) = p.copy(lightAmount = 0.0, starLight = 0.0, goldLight = 0.0)
        // A : cœur de l'oculus, couronne de l'oculus, lancettes rayonnantes, lobes, grandes lancettes, trèfles des têtes, bord
        fun a(nom: String, ocIn: ColorRGBa, ocLancet: ColorRGBa, rays: ColorRGBa, lobes: ColorRGBa, lancets: ColorRGBa,
              h2: ColorRGBa, bord: ColorRGBa) =
            sansLumiere(roseOf(ROUGE_A_4NOV, nom)).copy(overrides = mapOf(
                "oculus.core" to ivory, "oculus.oc_in" to ocIn, "oculus.oc_out" to g, "oc_lancet" to ocLancet,
                "spandrel1.inner" to g, "sub_lancet.field0" to rays, "sub_lancet.field1" to rays, "arch_spandrel" to lobes,
                "head_core" to gold, "head_lune" to g, "spandrel1.outer" to g,
                "lancet2.inner" to lancets, "lancet2.middle" to lancets, "lancet2.head" to lancets,
                "h2_core" to h2, "spandrel2" to bord))
        fun crown(footA: ColorRGBa, footB: ColorRGBa, middleA: ColorRGBa, middleB: ColorRGBa, ogeeA: ColorRGBa, ogeeB: ColorRGBa) = mapOf(
            "footA" to footA, "footB" to footB, "middleA" to middleA, "middleB" to middleB, "ogeeA" to ogeeA, "ogeeB" to ogeeB)
        // B1 : fond derrière les amandes (acc), contour des amandes (mid0), deux teintes des moitiés (inversées sur l'axe), petites amandes
        fun b1(nom: String, acc: ColorRGBa, contour: ColorRGBa, almA: ColorRGBa, almB: ColorRGBa, small: ColorRGBa,
               cr: Map<String, ColorRGBa>): RosacePalette {
            val base = sansLumiere(roseOf(ROUGE_B1_4NOV, nom))
            return base.copy(middle = contour to base.middle.second, deepBig = g, accent = acc, gold = gold,
                overrides = base.overrides + cr + mapOf("almondA" to almA, "almondAShade" to almA, "almondB" to almB,
                    "almondA#axis" to almB, "almondAShade#axis" to almB, "almondB#axis" to almA, "small" to small))
        }
        // B2 : fond derrière l'étoile (acc), bandes de l'entrelacs (mid1), anneau du médaillon (cen1), deux tons des branches
        fun b2(nom: String, acc: ColorRGBa, bands: ColorRGBa, ring: ColorRGBa, branch: ColorRGBa, branchShade: ColorRGBa,
               cr: Map<String, ColorRGBa>): RosacePalette {
            val base = sansLumiere(roseOf(ROUGE_B2_4NOV, nom))
            return base.copy(middle = base.middle.first to bands, centre = base.centre.first to ring, deepBig = g, accent = acc,
                gold = gold, overrides = base.overrides + cr + mapOf("branchA" to branch, "branchB" to branchShade,
                    "branchAxis" to branch, "branchAxisShade" to branchShade, "branchRoot" to branch))
        }
        val crClair = crown(f2, f2, p1, p1, p2, p2)
        listOf(
            Triple("ROSE_A-d-rayonnement-floral", "A", a("Rose Laetare — A-d rayonnement floral (étape 3)", g, f2, p1, p2, p2, g, f2)),
            Triple("ROSE_A-e-intermediaire", "A", a("Rose Laetare — A-e rose intermédiaire (étape 3)", g, f2, p1, m70, p2, g, f2)),
            Triple("ROSE_A-f-rayonnement-contraste", "A", a("Rose Laetare — A-f rayonnement contrasté (étape 3)", goldPale, p2, p2, g, p1, g, p2)),
            Triple("ROSE_B1-C-amandes-lumineuses", "B1", b1("Rose Laetare — B1-C amandes lumineuses (étape 3)", d46, g, f1, p2, g, crClair)),
            Triple("ROSE_B1-D-amandes-ciselees", "B1", b1("Rose Laetare — B1-D amandes ciselées (étape 3)", g, p1, f1, p2, gold,
                crown(p1, p1, p2, p2, d46, d46))),
            Triple("ROSE_B1-E-fond-clair-sans-lumiere", "B1", b1("Rose Laetare — B1-E fond clair sans lumière (étape 3)", f2, g, f1, p2, g, crClair)),
            Triple("ROSE_B2-C-etoile-architecturale", "B2", b2("Rose Laetare — B2-C étoile architecturale (étape 3)", p2, g, g, f1, p1, crClair)),
            Triple("ROSE_B2-D-etoile-precieuse", "B2", b2("Rose Laetare — B2-D étoile précieuse (étape 3)", p1, d46, g, f1, p2,
                crown(p1, f2, p2, p1, g, p2))),
            Triple("ROSE_B2-E-intermediaire", "B2", b2("Rose Laetare — B2-E rose intermédiaire (étape 3)", m70, g, g, f1, p1, crClair)))
    }

    /** Rose Laetare pour A, B1 et B2, étape 4 (3 déc. 2026) : six versions,
     *  deux par rosace, sur la structure commune des familles validées (bleu
     *  marial, rouge, violet, vert) : un cœur lumineux, une couronne sombre et
     *  des ouvertures claires. Grammaire : deux sombres seulement, grenat
     *  #740D3F (0,37) et framboise #952756 (0,46) ; quatre clairs, #FFF0F1,
     *  #F9E3E8, #F5C4D0 et #EFA5BA (0,97 à 0,80) ; rien entre 0,47 et 0,80
     *  (zone du vieux rose et du bonbon) ; or #E8BE5A seulement serti dans le
     *  grenat ou le framboise ; hostie ivoire sertie de grenat (pas de cœur
     *  doré en « pâquerette ») ; têtes des grandes lancettes de A de la même
     *  teinte que les écoinçons du bord (couronne continue, pas de
     *  « napperon ») ; aucune lumière directionnelle. Clarté moyenne visée :
     *  0,55 à 0,62, soit environ 0,15 sous la C2 (0,75), comme dans la famille
     *  mariale (A 0,59, B1 0,60, B2 0,62, C2 0,69). */
    val ROSE_ABX_PISTES_4: List<Triple<String, String, RosacePalette>> by lazy {
        val g = c("#740D3F"); val d46 = c("#952756"); val f1 = c("#FFF0F1"); val f2 = c("#F9E3E8"); val p1 = c("#F5C4D0")
        val p2 = c("#EFA5BA"); val gold = c("#E8BE5A"); val ivory = c("#F2E8CE")
        fun sansLumiere(p: RosacePalette) = p.copy(lightAmount = 0.0, starLight = 0.0, goldLight = 0.0)
        // A : couronne de l'oculus (heart), lancettes rayonnantes (rays), lobes, trois bandes des grandes lancettes, bord
        fun a(nom: String, heart: ColorRGBa, rays: ColorRGBa, lobes: ColorRGBa, bas: ColorRGBa, milieu: ColorRGBa,
              tete: ColorRGBa, bord: ColorRGBa) =
            sansLumiere(roseOf(ROUGE_A_4NOV, nom)).copy(overrides = mapOf(
                "oculus.core" to ivory, "oculus.oc_in" to g, "oculus.oc_out" to g, "oc_lancet" to heart,
                "spandrel1.inner" to d46, "sub_lancet.field0" to rays, "sub_lancet.field1" to rays, "arch_spandrel" to lobes,
                "head_core" to gold, "head_lune" to g, "spandrel1.outer" to g,
                "lancet2.inner" to bas, "lancet2.middle" to milieu, "lancet2.head" to tete,
                "h2_core" to gold, "spandrel2" to bord))
        val couronne = mapOf("footA" to p1, "footB" to p1, "middleA" to p2, "middleB" to p2, "ogeeA" to g, "ogeeB" to g)
        fun b1(nom: String, acc: ColorRGBa, contour: ColorRGBa, small: ColorRGBa): RosacePalette {
            val base = sansLumiere(roseOf(ROUGE_B1_4NOV, nom))
            return base.copy(middle = contour to base.middle.second, deepBig = g, accent = acc, gold = gold,
                overrides = base.overrides + couronne + mapOf("almondA" to f1, "almondAShade" to f1, "almondB" to p2,
                    "almondA#axis" to p2, "almondAShade#axis" to p2, "almondB#axis" to f1, "small" to small))
        }
        fun b2(nom: String, acc: ColorRGBa, ring: ColorRGBa, branch: ColorRGBa, branchShade: ColorRGBa): RosacePalette {
            val base = sansLumiere(roseOf(ROUGE_B2_4NOV, nom))
            return base.copy(middle = base.middle.first to f1, centre = base.centre.first to ring, deepBig = g, accent = acc,
                gold = gold, overrides = base.overrides + couronne + mapOf("branchA" to branch, "branchB" to branchShade,
                    "branchAxis" to branch, "branchAxisShade" to branchShade, "branchRoot" to branch))
        }
        listOf(
            Triple("ROSE_A-g-couronne-grenat", "A", a("Rose Laetare — A-g couronne grenat (étape 4)", f1, p1, d46, p2, g, g, g)),
            Triple("ROSE_A-h-couronne-framboise", "A", a("Rose Laetare — A-h couronne framboise (étape 4)", f2, p1, d46, p2, d46, d46, d46)),
            Triple("ROSE_B1-F-ecrin-framboise", "B1", b1("Rose Laetare — B1-F écrin framboise (étape 4)", d46, g, g)),
            Triple("ROSE_B1-G-ecrin-grenat", "B1", b1("Rose Laetare — B1-G écrin grenat (étape 4)", g, p1, gold)),
            Triple("ROSE_B2-F-ecrin-framboise", "B2", b2("Rose Laetare — B2-F écrin framboise (étape 4)", d46, g, f2, p1)),
            Triple("ROSE_B2-G-ecrin-grenat", "B2", b2("Rose Laetare — B2-G écrin grenat (étape 4)", g, d46, p1, p2)))
    }

    /** Rose Laetare pour A, B1 et B2, étape 5 (3 déc. 2026, arbitrages de
     *  Laetitia et de l'autre IA sur l'étape 4) : huit versions, sans framboise
     *  (trop proche de #982B58, écarté pour la croix de la C2). Sombres :
     *  grenat #740D3F et grenat profond #4F0329 ; clairs : #FFF0F1, #F9E3E8,
     *  #F5C4D0, et #EFA5BA en petites surfaces seulement ; or #E8BE5A sur
     *  sombre. Aucune lumière directionnelle.
     *  A-G : grenat dominant, lancettes rayonnantes blanc rosé, centre grenat
     *  et ivoire. A-I : A-G avec alternance symétrique, d'un lobe à l'autre,
     *  des paires de grandes lancettes et de lancettes rayonnantes
     *  (altQualifiers) ; dans les paires éclaircies, les trèfles des têtes
     *  passent en grenat profond (l'or ne touche pas le rose clair). B1 : fond grenat, grandes amandes alternées #FFF0F1 /
     *  #F5C4D0, contour #EFA5BA ; petites amandes grenat profond (F) ou or (G) ;
     *  B1-E : témoin clair de l'étape 3 inchangé. B2 : branches en deux teintes
     *  réparties comme dans toutes les B2 validées (bleu marial, vert, violet,
     *  rouge) : « branchAxis » (moitié de l'étoile côté lumière) plus claire,
     *  « branchAxisShade » (autre moitié) plus soutenue, petites pièces
     *  « branchRoot » de la teinte claire. (Premier jet : répartition en croix
     *  par symQualifiers, refusée par Laetitia.) Fonds #F9E3E8 (F), #FFF0F1 (G),
     *  grenat (H). */
    val ROSE_ABX_PISTES_5: List<Triple<String, String, RosacePalette>> by lazy {
        val g = c("#740D3F"); val g2 = c("#4F0329"); val f1 = c("#FFF0F1"); val f2 = c("#F9E3E8"); val p1 = c("#F5C4D0")
        val p2 = c("#EFA5BA"); val gold = c("#E8BE5A"); val ivory = c("#F2E8CE")
        fun sansLumiere(p: RosacePalette) = p.copy(lightAmount = 0.0, starLight = 0.0, goldLight = 0.0)
        val aBase = mapOf(
            "oculus.core" to ivory, "oculus.oc_in" to g, "oculus.oc_out" to g, "oc_lancet" to p2, "spandrel1.inner" to g,
            "sub_lancet.field0" to f1, "sub_lancet.field1" to f1, "arch_spandrel" to g, "head_core" to gold, "head_lune" to g,
            "spandrel1.outer" to g2, "lancet2.inner" to p1, "lancet2.middle" to g, "lancet2.head" to g,
            "h2_core" to gold, "spandrel2" to g)
        fun a(nom: String, extra: Map<String, ColorRGBa> = emptyMap()) =
            sansLumiere(roseOf(ROUGE_A_4NOV, nom)).copy(altQualifiers = extra.isNotEmpty(), overrides = aBase + extra)
        val couronne = mapOf("footA" to f2, "footB" to f2, "middleA" to p1, "middleB" to p1, "ogeeA" to g, "ogeeB" to g)
        fun b1(nom: String, small: ColorRGBa): RosacePalette {
            val base = sansLumiere(roseOf(ROUGE_B1_4NOV, nom))
            return base.copy(middle = p2 to base.middle.second, deepBig = g, accent = g, gold = gold,
                overrides = base.overrides + couronne + mapOf("almondA" to f1, "almondAShade" to f1, "almondB" to p1,
                    "almondA#axis" to p1, "almondAShade#axis" to p1, "almondB#axis" to f1, "small" to small))
        }
        // B2 : fond (acc), rubans de l'entrelacs (mid1), anneau du médaillon (cen1), teinte claire et teinte soutenue des branches
        fun b2(nom: String, acc: ColorRGBa, bands: ColorRGBa, ring: ColorRGBa, clair: ColorRGBa, soutenu: ColorRGBa): RosacePalette {
            val base = sansLumiere(roseOf(ROUGE_B2_4NOV, nom))
            return base.copy(middle = base.middle.first to bands, centre = base.centre.first to ring, deepBig = g, accent = acc,
                gold = gold, overrides = base.overrides + couronne + mapOf("branchA" to clair, "branchB" to soutenu,
                    "branchAxis" to clair, "branchAxisShade" to soutenu, "branchRoot" to clair))
        }
        val b1Temoin = ROSE_ABX_PISTES_3.first { it.first == "ROSE_B1-E-fond-clair-sans-lumiere" }.third
        listOf(
            Triple("ROSE_A-G-grenat-dominant", "A", a("Rose Laetare — A-G grenat dominant (étape 5)")),
            Triple("ROSE_A-I-alternance", "A", a("Rose Laetare — A-I alternance architecturale (étape 5)", mapOf(
                "lancet2.inner#alt" to f1, "lancet2.middle#alt" to p1, "h2_core#alt" to g2,
                "sub_lancet.field0#alt" to p1, "sub_lancet.field1#alt" to p1))),
            Triple("ROSE_B1-F-petites-amandes-grenat", "B1", b1("Rose Laetare — B1-F petites amandes grenat (étape 5)", g2)),
            Triple("ROSE_B1-G-petites-amandes-or", "B1", b1("Rose Laetare — B1-G petites amandes dorées (étape 5)", gold)),
            Triple("ROSE_B1-E-temoin-clair", "B1", b1Temoin.copy(name = "Rose Laetare — B1-E témoin clair (étape 3, inchangée)")),
            Triple("ROSE_B2-F-etoile-architecturale", "B2", b2("Rose Laetare — B2-F étoile architecturale (étape 5)", f2, g, g, p1, p2)),
            Triple("ROSE_B2-G-etoile-lumineuse", "B2", b2("Rose Laetare — B2-G étoile lumineuse (étape 5)", f1, p2, g, f2, p1)),
            Triple("ROSE_B2-H-etoile-profonde", "B2", b2("Rose Laetare — B2-H étoile profonde (étape 5)", g, f1, g2, f1, p1)))
    }

    /** Rose Laetare pour A, B1 et B2, étape 6 (3 déc. 2026, avis de Laetitia
     *  sur l'étape 5) : A-I refusée (« colorié au hasard ») ; A-G trop uniforme
     *  vers le bord, passages trop abrupts : la couronne de A est désormais
     *  dégradée du clair au grenat, puis grenat profond au bord (A-J, A-K) ;
     *  les trèfles des têtes ne sont plus dorés, car ils touchent alors le rose
     *  clair du milieu des lancettes (ivoire dans A-J, grenat profond dans A-K).
     *  B1 : fond du médaillon (derrière les mandorles dorées) en blanc froid
     *  #FAF9FB au lieu de l'ivoire ; petites amandes dorées sur fond sombre
     *  (B1-G ; les petites amandes grenat éteignaient la composition) ; B1-E
     *  (préférée de Laetitia : la plus joyeuse et la plus proche de la C2)
     *  inchangée à part le médaillon. B2 : B2-F et B2-G (préférées), enrichies :
     *  fond de l'étoile plus clair que le pied des lancettes de la couronne,
     *  bordure grenat profond #4F0329, plus sombre que les têtes des lancettes. */
    val ROSE_ABX_PISTES_6: List<Triple<String, String, RosacePalette>> by lazy {
        val g = c("#740D3F"); val g2 = c("#4F0329"); val f1 = c("#FFF0F1"); val f2 = c("#F9E3E8"); val p1 = c("#F5C4D0")
        val p2 = c("#EFA5BA"); val gold = c("#E8BE5A"); val ivory = c("#F2E8CE"); val blancFroid = c("#FAF9FB")
        fun sansLumiere(p: RosacePalette) = p.copy(lightAmount = 0.0, starLight = 0.0, goldLight = 0.0)
        fun a(nom: String, bas: ColorRGBa, milieu: ColorRGBa, trefle: ColorRGBa) =
            sansLumiere(roseOf(ROUGE_A_4NOV, nom)).copy(overrides = mapOf(
                "oculus.core" to ivory, "oculus.oc_in" to g, "oculus.oc_out" to g, "oc_lancet" to p2, "spandrel1.inner" to g,
                "sub_lancet.field0" to f1, "sub_lancet.field1" to f1, "arch_spandrel" to g, "head_core" to gold, "head_lune" to g,
                "spandrel1.outer" to g2, "lancet2.inner" to bas, "lancet2.middle" to milieu, "lancet2.head" to g,
                "h2_core" to trefle, "spandrel2" to g2))
        val etape5 = ROSE_ABX_PISTES_5.associate { it.first to it.third }
        val etape3 = ROSE_ABX_PISTES_3.associate { it.first to it.third }
        fun b2(nom: String, base: RosacePalette, fond: ColorRGBa, pied: ColorRGBa, milieu: ColorRGBa) = base.copy(
            name = nom, accent = fond, deepBig = g2, overrides = base.overrides + mapOf(
                "footA" to pied, "footB" to pied, "middleA" to milieu, "middleB" to milieu))
        listOf(
            Triple("ROSE_A-J-couronne-degradee-claire", "A", a("Rose Laetare — A-J couronne dégradée claire (étape 6)", f2, p1, ivory)),
            Triple("ROSE_A-K-couronne-degradee-rose", "A", a("Rose Laetare — A-K couronne dégradée rose (étape 6)", p1, p2, g2)),
            Triple("ROSE_B1-E-clair", "B1", etape3.getValue("ROSE_B1-E-fond-clair-sans-lumiere")
                .copy(name = "Rose Laetare — B1-E clair, médaillon blanc froid (étape 6)", veryPale = blancFroid)),
            Triple("ROSE_B1-G-or", "B1", etape5.getValue("ROSE_B1-G-petites-amandes-or")
                .copy(name = "Rose Laetare — B1-G fond grenat, médaillon blanc froid (étape 6)", veryPale = blancFroid)),
            Triple("ROSE_B2-F-etoile", "B2", b2("Rose Laetare — B2-F étoile, couronne enrichie (étape 6)",
                etape5.getValue("ROSE_B2-F-etoile-architecturale"), f1, f2, p1)),
            Triple("ROSE_B2-G-etoile", "B2", b2("Rose Laetare — B2-G étoile lumineuse, couronne enrichie (étape 6)",
                etape5.getValue("ROSE_B2-G-etoile-lumineuse"), f1, p1, p2)))
    }

    /** Rose Laetare pour A, B1 et B2, étape 7 (3 déc. 2026). A, carte blanche
     *  donnée à Claude : la logique de B1-E (préférée de Laetitia) transposée.
     *  Un champ clair et nacré ; un dessin grenat fort et lisible, la couronne
     *  des 12 lobes (comme les contours des amandes de B1, ou la croix de la
     *  C2), avec les trèfles dorés de leurs médaillons sertis de grenat ; une
     *  couronne extérieure continue (têtes des grandes lancettes et écoinçons
     *  du bord en grenat, pas de « napperon »), avec ses 24 trèfles dorés
     *  sertis de grenat ; le rose concentré au cœur, comme une lumière qui
     *  rayonne de l'hostie. A-O « cœur de rose » : pétales de l'oculus #EFA5BA,
     *  lancettes rayonnantes #F5C4D0, tout le reste nacré (#FFF0F1, #F9E3E8).
     *  A-P « disque rose » : lancettes rayonnantes blanc rosé, fond des lobes
     *  #F5C4D0 (les lobes grenat s'y détachent comme les amandes de B1-E).
     *  B1 : bordure #4F0329, identique à celle des B2 (demande de Laetitia).
     *  B2 : anneau du médaillon clair et lumineux, comme dans la B2 mariale :
     *  #F9E3E8 (B2-F, B2-G) ou rose clair #F5C4D0 (B2-F rose). */
    val ROSE_ABX_PISTES_7: List<Triple<String, String, RosacePalette>> by lazy {
        val g = c("#740D3F"); val g2 = c("#4F0329"); val f1 = c("#FFF0F1"); val f2 = c("#F9E3E8"); val p1 = c("#F5C4D0")
        val p2 = c("#EFA5BA"); val gold = c("#E8BE5A"); val ivory = c("#F2E8CE")
        fun sansLumiere(p: RosacePalette) = p.copy(lightAmount = 0.0, starLight = 0.0, goldLight = 0.0)
        fun a(nom: String, rays: ColorRGBa, entreLobes: ColorRGBa, bas: ColorRGBa, milieu: ColorRGBa) =
            sansLumiere(roseOf(ROUGE_A_4NOV, nom)).copy(overrides = mapOf(
                "oculus.core" to ivory, "oculus.oc_in" to g, "oculus.oc_out" to g, "oc_lancet" to p2, "spandrel1.inner" to g,
                "sub_lancet.field0" to rays, "sub_lancet.field1" to rays, "arch_spandrel" to g, "head_core" to gold, "head_lune" to g,
                "spandrel1.outer" to entreLobes, "lancet2.inner" to bas, "lancet2.middle" to milieu, "lancet2.head" to g,
                "h2_core" to gold, "spandrel2" to g))
        val e6 = ROSE_ABX_PISTES_6.associate { it.first to it.third }
        fun anneau(p: RosacePalette, nom: String, ring: ColorRGBa) = p.copy(name = nom, centre = p.centre.first to ring)
        listOf(
            Triple("ROSE_A-O-coeur-de-rose", "A", a("Rose Laetare — A-O cœur de rose (étape 7)", p1, f1, f1, f2)),
            Triple("ROSE_A-P-disque-rose", "A", a("Rose Laetare — A-P disque rose (étape 7)", f2, p1, f1, f2)),
            Triple("ROSE_B1-E-clair", "B1", e6.getValue("ROSE_B1-E-clair").copy(
                name = "Rose Laetare — B1-E clair, bordure des B2 (étape 7)", deepBig = g2)),
            Triple("ROSE_B1-G-or", "B1", e6.getValue("ROSE_B1-G-or").copy(
                name = "Rose Laetare — B1-G fond grenat, bordure des B2 (étape 7)", deepBig = g2)),
            Triple("ROSE_B2-F-anneau-clair", "B2", anneau(e6.getValue("ROSE_B2-F-etoile"), "Rose Laetare — B2-F anneau clair (étape 7)", f2)),
            Triple("ROSE_B2-F-anneau-rose", "B2", anneau(e6.getValue("ROSE_B2-F-etoile"), "Rose Laetare — B2-F anneau rose clair (étape 7)", p1)),
            Triple("ROSE_B2-G-anneau-clair", "B2", anneau(e6.getValue("ROSE_B2-G-etoile"), "Rose Laetare — B2-G anneau clair (étape 7)", f2)))
    }

    /** Rose Laetare pour A, étape 8 (3 déc. 2026), deux demandes de Laetitia.
     *  (2) La A mariale validée (MARIAL_MAJESTE_A) transposée en rose, teinte
     *  par teinte, avec le même mécanisme (dégradé du bord vers le cœur,
     *  couronne extérieure unie) : clairs (clarté ≥ 0,70) à la même clarté,
     *  teinte 0°, saturation des roses clairs de la C2 ; les bleus moyens
     *  #7AA4DA et #8DB7DF (0,71 et 0,76) remontés à 0,78 et 0,81 pour sortir
     *  de la zone du vieux rose ; sombres ramenés sur l'échelle du grenat
     *  (0,28 inchangé, 0,36 → 0,36, 0,60 → 0,47 ; teinte 358°, saturation
     *  0,11 à 0,14) ; or #E8BE5A ; pierre #D9DAD6 et plombs #12080C. Deux
     *  versions : sans lumière (règle de la rose) et avec la lumière 24 de la
     *  mariale. (1) A-R « rubis » : proposition de Claude sans tenir compte
     *  des goûts de Laetitia : un vrai verre rubis, saturé et chaud (teinte 6 à
     *  12°), dégradé du rubis profond au bord vers le rose clair au cœur, sur
     *  la même construction que la mariale ; clarté moyenne nettement plus
     *  basse que la C2. */
    private val roseMarialBord = listOf("#6E0B3C", "#7B1746", "#EAA0B6", "#F1AEC1", "#FBFBFC", "#F9E4E9", "#4E0328", "#640835", "#84204D", "#E8BE5A", "#FDECF0")
    private val roseMarialCoeur = listOf("#7F1A48", "#86224E", "#F0ABBF", "#F4C2D0", "#FCFBF8", "#FBE9ED", "#6F0B3C", "#7B1645", "#932F59", "#E8BE5A", "#FEF0F3")
    private val rubisBord = listOf("#870037", "#9F1746", "#B32F5A", "#EFA6B9", "#FBFBFC", "#FEE3E9", "#450426", "#5B0631", "#B11F4B", "#E8BE5A", "#FBEEF0")
    private val rubisCoeur = listOf("#B52F4E", "#C74664", "#F0A6B7", "#F8C9D3", "#FCFBF8", "#FEE8EC", "#610D35", "#771142", "#D86A82", "#E8BE5A", "#FDF2F4")
    val ROSE_ABX_PISTES_8: List<Triple<String, String, RosacePalette>> by lazy {
        val lead = c("#12080C")
        fun plombs(p: RosacePalette, light: Double) = p.copy(lightAmount = light, lead = lead, leadFine = lead,
            inner = p.inner?.copy(lead = lead, leadFine = lead))
        listOf(
            Triple("ROSE_A-M-mariale-transposee", "A", plombs(marialPair("Rose Laetare — A mariale transposée, sans lumière (étape 8)",
                roseMarialBord, roseMarialCoeur, "A", 0.92, 0.30, false, "#7E1948"), 0.0)),
            Triple("ROSE_A-M-mariale-transposee-lumiere", "A", plombs(marialPair("Rose Laetare — A mariale transposée, lumière 24 (étape 8)",
                roseMarialBord, roseMarialCoeur, "A", 0.92, 0.30, false, "#7E1948"), 24.0)),
            Triple("ROSE_A-R-rubis", "A", plombs(marialPair("Rose Laetare — A-R rubis, proposition de Claude (étape 8)",
                rubisBord, rubisCoeur, "A", 0.92, 0.30, false, "#870037"), 0.0)))
    }

    /** Rose Laetare pour A, B1 et B2, étape 9 (3 déc. 2026, brief de l'autre IA,
     *  arbitré par Laetitia) : palette du brief, grenat cathédrale #740D3F,
     *  grenat lumineux #952756, rose quartz #EFA5BA (petites surfaces), rose
     *  cristal #F5D4DE (grandes surfaces, clarté 0,90), ivoire nacré #FFF0E8,
     *  ivoire lumineux #F2E8CE, or #E8BE5A ; hostie ivoire #F2E8CE (choix de
     *  Laetitia, au lieu du blanc du brief) ; aucune lumière directionnelle.
     *  A1 « rose de lumière », A2 « cœur joaillier », A3 « rose architecturale »,
     *  A4 « rose florale ». B1-F : B1-E de l'étape 7 avec un fond rose cristal,
     *  accolades de la couronne en grenat ; B1-G : fond grenat, petites amandes
     *  en grenat lumineux (en grenat cathédrale, elles disparaîtraient dans le
     *  fond) ; B1-G2 : B1-G de l'étape 7, petites amandes dorées. B2 (base
     *  B2-F, sans répartition symétrique, choix de Laetitia) : B2-F1 témoin
     *  (B2-F de l'étape 6, anneau grenat) ; B2-F3 centre renforcé (anneau grenat
     *  profond #4F0329, triangles du médaillon en ivoire nacré). Or : jamais au
     *  contact du rose quartz ; trèfles des têtes dorés seulement s'ils touchent
     *  l'ivoire nacré (A3, A4) ; médaillons dorés de A1 et A2 séparés des lobes
     *  par l'anneau de pierre du médaillon. */
    val ROSE_ABX_PISTES_9: List<Triple<String, String, RosacePalette>> by lazy {
        val g = c("#740D3F"); val gl = c("#952756"); val q = c("#EFA5BA"); val rc = c("#F5D4DE"); val n = c("#FFF0E8")
        val iv = c("#F2E8CE"); val gold = c("#E8BE5A"); val g2 = c("#4F0329")
        fun a(nom: String, oc: Pair<ColorRGBa, ColorRGBa>, petales: ColorRGBa, rays: Pair<ColorRGBa, ColorRGBa>, lobes: ColorRGBa,
              medaillon: ColorRGBa, lunules: ColorRGBa, ecoincons: ColorRGBa, lancettes: Triple<ColorRGBa, ColorRGBa, ColorRGBa>,
              trefles: ColorRGBa, bord: ColorRGBa) =
            roseOf(ROUGE_A_4NOV, nom).copy(lightAmount = 0.0, starLight = 0.0, goldLight = 0.0, overrides = mapOf(
                "oculus.core" to iv, "oculus.oc_in" to oc.first, "oculus.oc_out" to oc.second, "oc_lancet" to petales,
                "spandrel1.inner" to g, "sub_lancet.field0" to rays.first, "sub_lancet.field1" to rays.second,
                "arch_spandrel" to lobes, "head_core" to medaillon, "head_lune" to lunules, "spandrel1.outer" to ecoincons,
                "lancet2.inner" to lancettes.first, "lancet2.middle" to lancettes.second, "lancet2.head" to lancettes.third,
                "h2_core" to trefles, "spandrel2" to bord))
        val e6 = ROSE_ABX_PISTES_6.associate { it.first to it.third }
        val e7 = ROSE_ABX_PISTES_7.associate { it.first to it.third }
        val b1e = e7.getValue("ROSE_B1-E-clair"); val b1g = e7.getValue("ROSE_B1-G-or"); val b2f = e6.getValue("ROSE_B2-F-etoile")
        listOf(
            Triple("ROSE_A1-rose-de-lumiere", "A", a("Rose Laetare — A1 rose de lumière (étape 9)",
                g to iv, rc, rc to n, rc, gold, g, gl, Triple(n, rc, g), n, g)),
            Triple("ROSE_A2-coeur-joaillier", "A", a("Rose Laetare — A2 cœur joaillier (étape 9)",
                g to iv, rc, n to n, g, gold, g, n, Triple(n, rc, g), gl, g)),
            Triple("ROSE_A3-rose-architecturale", "A", a("Rose Laetare — A3 rose architecturale (étape 9)",
                g to g, iv, rc to rc, g, q, g, g, Triple(rc, n, g), gold, g)),
            Triple("ROSE_A4-rose-florale", "A", a("Rose Laetare — A4 rose florale (étape 9)",
                g to g, n, rc to rc, q, n, g, g, Triple(n, n, gl), gold, gl)),
            Triple("ROSE_B1-F-fond-rose-cristal", "B1", b1e.copy(name = "Rose Laetare — B1-F fond rose cristal (étape 9)",
                accent = rc, overrides = b1e.overrides + mapOf("ogeeA" to g, "ogeeB" to g))),
            Triple("ROSE_B1-G-petites-amandes-grenat", "B1", b1g.copy(name = "Rose Laetare — B1-G petites amandes grenat lumineux (étape 9)",
                overrides = b1g.overrides + mapOf("small" to gl))),
            Triple("ROSE_B1-G2-petites-amandes-or", "B1", b1g.copy(name = "Rose Laetare — B1-G2 petites amandes dorées (étape 9)")),
            Triple("ROSE_B2-F1-temoin", "B2", b2f.copy(name = "Rose Laetare — B2-F1 témoin, anneau grenat (étape 9)")),
            Triple("ROSE_B2-F3-centre-renforce", "B2", b2f.copy(name = "Rose Laetare — B2-F3 centre renforcé (étape 9)",
                centre = b2f.centre.first to g2, veryPale = n)))
    }

    /** Rose Laetare pour A, étape 10 (3 déc. 2026) : après neuf étapes de A
     *  claires refusées (napperon, dentelle), Laetitia accepte une exception :
     *  une A grenat et or, la sœur profonde de la série (dans toutes les
     *  familles validées, la A est déjà la plus sombre). Teintes de la C2
     *  seulement : grenat #740D3F, grenat profond #4F0329, or #E8BE5A, hostie
     *  #F2E8CE, clairs #FFF0F1 et rose cristal #F5D4DE ; pas d'écarlate ni de
     *  framboise (pour rester distincte de la A rouge) ; oculus grenat autour
     *  de l'hostie (pas de cœur doré en « pâquerette ») ; la lumière vient du
     *  cœur ; or serti dans le grenat (médaillons des lobes, trèfles des
     *  têtes) ; aucune lumière directionnelle.
     *  GO1 « écrin » : cœur clair (pétales blanc rosé, lancettes rayonnantes
     *  rose cristal à tête blanc rosé), tout le reste grenat, couronne
     *  étagée du grenat au grenat profond. GO2 « couronne ajourée » : GO1 avec
     *  pétales rose cristal, rayons blanc rosé et un anneau de lumière rose
     *  cristal au pied des grandes lancettes. GO3 « orfèvre » : pétales de
     *  l'oculus grenat, petits écoinçons dorés autour d'eux, seule la
     *  couronne des lancettes rayonnantes est claire ; lobes grenat profond. */
    val ROSE_ABX_PISTES_10: List<Triple<String, String, RosacePalette>> by lazy {
        val g = c("#740D3F"); val g2 = c("#4F0329"); val f1 = c("#FFF0F1"); val rc = c("#F5D4DE")
        val gold = c("#E8BE5A"); val iv = c("#F2E8CE")
        fun a(nom: String, ocOut: ColorRGBa, petales: ColorRGBa, sp1i: ColorRGBa, rays: Pair<ColorRGBa, ColorRGBa>, lobes: ColorRGBa,
              lunules: ColorRGBa, ecoincons: ColorRGBa, lancettes: Triple<ColorRGBa, ColorRGBa, ColorRGBa>) =
            roseOf(ROUGE_A_4NOV, nom).copy(lightAmount = 0.0, starLight = 0.0, goldLight = 0.0, overrides = mapOf(
                "oculus.core" to iv, "oculus.oc_in" to g, "oculus.oc_out" to ocOut, "oc_lancet" to petales,
                "spandrel1.inner" to sp1i, "sub_lancet.field0" to rays.first, "sub_lancet.field1" to rays.second,
                "arch_spandrel" to lobes, "head_core" to gold, "head_lune" to lunules, "spandrel1.outer" to ecoincons,
                "lancet2.inner" to lancettes.first, "lancet2.middle" to lancettes.second, "lancet2.head" to lancettes.third,
                "h2_core" to gold, "spandrel2" to g2))
        listOf(
            Triple("ROSE_A-GO1-ecrin", "A", a("Rose Laetare — A-GO1 grenat et or, écrin (étape 10)",
                g, f1, g, rc to f1, g, g2, g2, Triple(g, g, g2))),
            Triple("ROSE_A-GO2-couronne-ajouree", "A", a("Rose Laetare — A-GO2 grenat et or, couronne ajourée (étape 10)",
                g, rc, g, f1 to f1, g, g2, g2, Triple(rc, g, g2))),
            Triple("ROSE_A-GO3-orfevre", "A", a("Rose Laetare — A-GO3 grenat et or, orfèvre (étape 10)",
                g2, g, gold, f1 to f1, g2, g, g, Triple(g, g2, g2))))
    }

    /** Rose Laetare pour A, étape 11 (3 déc. 2026) : retour à la A de GRENAT_OR
     *  (validée le 2 nov., aimée de Laetitia), dont l'échelle continue de onze
     *  teintes (0,26 à 0,93, avec des demi-teintes roses) manquait à toutes les
     *  A roses des étapes 1 à 10. Structure de GRENAT_OR inchangée (mêmes
     *  rôles, mêmes alternances) ; seules les couleurs sont mises au niveau de
     *  la série : grenat de la C2 #740D3F, échelle ramenée à sa teinte (358°)
     *  à clarté égale, or #E8BE5A, hostie #F2E8CE, pierre #D9DAD6, plombs
     *  #12080C. A-GO-11a : GRENAT_OR d'origine, pour mémoire. A-GO-11b :
     *  modernisée, saturations d'origine. A-GO-11c : modernisée, demi-teintes
     *  plus saturées (moins poudrées). A-GO-11d : 11b sans alternance de
     *  couleurs dans la couronne extérieure (demande de Laetitia) : milieu des
     *  grandes lancettes uni en accent (0,51), bord uni en grands fonds (0,32),
     *  soit une progression régulière 0,70 → 0,51 → 0,37 → 0,32 vers le bord. */
    val ROSE_ABX_PISTES_11: List<Triple<String, String, RosacePalette>> by lazy {
        fun moderne(nom: String, acc: String, rose: String, roseClair: String) = GRENAT_OR.copy(name = nom,
            outer = c("#740D3F") to c("#861D4D"), middle = c(rose) to c(roseClair), centre = c("#F2E8CE") to c("#E8C2CD"),
            deep = c("#430924"), deepBig = c("#5B1133"), accent = c(acc), gold = c("#E8BE5A"), cross = c("#F2E8CE"),
            veryPale = c("#F9E3E8"), stone = c("#D9DAD6"), lead = c("#12080C"), leadFine = c("#12080C"))
        val b = moderne("Rose Laetare — A grenat et or modernisée (étape 11)", "#9A4566", "#CA889E", "#DBA6B7")
        listOf(
            Triple("ROSE_A-GO-11a-GRENAT_OR-origine", "A", GRENAT_OR.copy(name = "Rose, grenat et or — A d'origine (2 nov.)")),
            Triple("ROSE_A-GO-11b-modernisee", "A", b),
            Triple("ROSE_A-GO-11c-modernisee-saturee", "A",
                moderne("Rose Laetare — A grenat et or modernisée, demi-teintes saturées (étape 11)", "#A53866", "#D5819E", "#E79FB7")),
            Triple("ROSE_A-GO-11d-couronne-unie", "A", b.copy(name = "Rose Laetare — A grenat et or modernisée, couronne unie (étape 11)",
                overrides = mapOf("lancet2.middle" to c("#9A4566"), "spandrel2" to c("#5B1133")))))
    }

    /** Rose Laetare pour A, étape 12 (3 déc. 2026, brief de l'autre IA) : A en
     *  grenat, or et ivoire, sans rose. Règle de Laetitia (3 déc.) : la
     *  couronne des 24 grandes lancettes est toujours d'une seule teinte
     *  (bas, milieu et tête). Chaque zone a une seule couleur (aucune
     *  alternance) ; aucune lumière directionnelle. Teintes : grenat #740D3F,
     *  grenat profond #4F0329, ivoire #F2E8CE (hostie comprise), ivoire clair
     *  #F9F3E3, or champagne #F4D489, or soutenu #E8BE5A (petites pièces).
     *  Centre : hostie sertie de grenat, puis une auréole d'or champagne
     *  (oc_out), pétales de l'oculus grenat (pas de « pâquerette »).
     *  A-G1 majesté architecturale : couronne grenat, anneau de lumière ivoire
     *  (lancettes rayonnantes et lobes), centre-joyau sombre.
     *  A-G2 joaillière : grenat dominant (couronne grenat profond), une seule
     *  plage ivoire (lancettes rayonnantes), or plus présent (petits
     *  écoinçons autour des pétales, lunules, trèfles).
     *  A-G3 rayonnement : deux masses seulement, un grand disque grenat et or
     *  autour de l'hostie et une couronne ivoire lumineuse (bord compris, pour
     *  ne pas découper de « napperon »). */
    val ROSE_ABX_PISTES_12: List<Triple<String, String, RosacePalette>> by lazy {
        val g = c("#740D3F"); val g2 = c("#4F0329"); val iv = c("#F2E8CE"); val iv2 = c("#F9F3E3")
        val orC = c("#F4D489"); val orS = c("#E8BE5A")
        fun a(nom: String, ocIn: ColorRGBa, ocOut: ColorRGBa, petales: ColorRGBa, sp1i: ColorRGBa, rays: ColorRGBa,
              lobes: ColorRGBa, medaillons: ColorRGBa, lunules: ColorRGBa, ecoincons: ColorRGBa, couronne: ColorRGBa,
              trefles: ColorRGBa, bord: ColorRGBa) =
            roseOf(ROUGE_A_4NOV, nom).copy(lightAmount = 0.0, starLight = 0.0, goldLight = 0.0, overrides = mapOf(
                "oculus.core" to iv, "oculus.oc_in" to ocIn, "oculus.oc_out" to ocOut, "oc_lancet" to petales,
                "spandrel1.inner" to sp1i, "sub_lancet.field0" to rays, "sub_lancet.field1" to rays,
                "arch_spandrel" to lobes, "head_core" to medaillons, "head_lune" to lunules, "spandrel1.outer" to ecoincons,
                "lancet2.inner" to couronne, "lancet2.middle" to couronne, "lancet2.head" to couronne,
                "h2_core" to trefles, "spandrel2" to bord))
        listOf(
            Triple("ROSE_A-G1-majeste-architecturale", "A", a("Grenat et or — A-G1 majesté architecturale (étape 12)",
                g, orC, g, g2, iv2, iv, orS, g, g2, g, orC, g2)),
            Triple("ROSE_A-G2-joailliere", "A", a("Grenat et or — A-G2 joaillière (étape 12)",
                g2, orC, g, orS, iv, g, orS, orC, g2, g2, orS, g)),
            Triple("ROSE_A-G3-rayonnement", "A", a("Grenat et or — A-G3 rayonnement (étape 12)",
                g2, orC, g, orS, g, g2, orC, g, g, iv2, orS, iv2)))
    }

    /** Rose Laetare pour A, étape 13 (3 déc. 2026) : transposition exacte de
     *  la A rouge validée (ROUGE_A_4NOV, même placement, pièce par pièce) dans
     *  la famille du grenat de la C2, par depuisRouge. Chaque rouge garde sa
     *  clarté et passe à la teinte du grenat (358° à 7°) : grenat #5A1032,
     *  carmin #771242, rubis foncé #8A1B4C, rubis #9D2453, écarlate #BA365F,
     *  écarlate clair #C33E64 ; ambre cuivré (pétales de l'oculus) #D25577 ;
     *  ambre (anneau de l'oculus) or champagne #F4D489 ; ors #DBA325 et
     *  #E8BE5A ; ivoires #F2E8CE. Pierre #D9DAD6, plombs #12080C. Comme
     *  toutes les A validées (rouge 10, violet 20, mariale 24), une lumière
     *  directionnelle module chaque pièce : c'est elle, avec l'échelle de
     *  douze teintes, qui évite l'aspect uniforme des étapes 10 et 12.
     *  A-T1 : couronne en trois bandes, comme la rouge (rubis, rubis foncé,
     *  carmin ; aucune alternance), lumière 10. A-T2 : couronne d'une seule
     *  teinte (rubis foncé), lumière 10. A-T3 : A-T1 avec lumière 20. */
    val ROSE_ABX_PISTES_13: List<Triple<String, String, RosacePalette>> by lazy {
        val cibles = listOf("#5A1032", "#771242", "#8A1B4C", "#9D2453", "#BA365F", "#C33E64",
            "#F4D489", "#D25577", "#DBA325", "#E8BE5A", "#F2E8CE", "#F2E8CE")
        fun t(nom: String, light: Double) = depuisRouge(ROUGE_A_4NOV, nom, cibles).copy(stone = c("#D9DAD6"),
            lead = c("#12080C"), leadFine = c("#12080C"), lightAmount = light)
        val t1 = t("Grenat — A-T1 transposition de la A rouge, couronne en bandes, lumière 10 (étape 13)", 10.0)
        val t2 = t("Grenat — A-T2 transposition de la A rouge, couronne d'une teinte, lumière 10 (étape 13)", 10.0)
        listOf(
            Triple("ROSE_A-T1-transposition-rouge", "A", t1),
            Triple("ROSE_A-T2-couronne-une-teinte", "A", t2.copy(overrides = t2.overrides + mapOf(
                "lancet2.inner" to c("#8A1B4C"), "lancet2.middle" to c("#8A1B4C"), "lancet2.head" to c("#8A1B4C")))),
            Triple("ROSE_A-T3-lumiere-20", "A", t("Grenat — A-T3 transposition de la A rouge, lumière 20 (étape 13)", 20.0)))
    }

    /** Rose Laetare pour A, étape 14 (3 déc. 2026). Règles communes : chaque
     *  zone d'une seule couleur, sans alternance ; couronne des 24 grandes
     *  lancettes d'une seule teinte (règle de Laetitia) ; aucune lumière
     *  directionnelle ; pierre #D9DAD6, plombs #12080C ; hostie #F2E8CE.
     *  A-R1 à A-R3, demande de Laetitia : de l'ivoire au rose pastel, beaucoup
     *  de rose cristal #F5D4DE, centre entièrement ivoire (hostie et oculus #F2E8CE, pétales #F9F3E3, plus clair pour ne pas jaunir ;
     *  pas de « marguerite inversée »), aucun or (accents nacrés #FAF5F9 ou
     *  argentés #B8BEC5 dans les trèfles des médaillons et des têtes) ; tête
     *  des lancettes rayonnantes jamais plus rose que leur corps ; bord de la
     *  teinte de la couronne (pas de « napperon »). R3 : un cran plus rose
     *  (lobes #F5C4D0, écoinçons et lunules #EFA5BA).
     *  A-G4 à A-G7, brief de l'autre IA : grenat et or, au moins 7 à 10
     *  teintes : très profond #3D041F, vin #5D192B, grenat #740D3F, framboise
     *  sombre #7C1F42, rubis foncé #8A1B4C, rubis #9D2453, rubis lumineux
     *  #BA365F et #C33E64 ; ivoires #F2E8CE, #F9F3E3, champagne clair #F8EED5 ;
     *  ors #F4D489, #DBA325, #F7E3B0. G7 : couleurs continues d'un anneau à
     *  l'autre (lancettes rayonnantes et couronne de la même teinte) pour
     *  rompre la lecture en cible. */
    val ROSE_ABX_PISTES_14: List<Triple<String, String, RosacePalette>> by lazy {
        fun a(nom: String, z: Map<String, String>) = roseOf(ROUGE_A_4NOV, nom).copy(lightAmount = 0.0, starLight = 0.0,
            goldLight = 0.0, overrides = z.mapValues { c(it.value) })
        listOf(
            Triple("ROSE_A-R1-ivoire-rose-cristal-nacre", "A", a("Rose Laetare — A-R1 ivoire et rose cristal, accents nacrés (étape 14)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#F2E8CE", "oculus.oc_out" to "#F2E8CE", "oc_lancet" to "#F9F3E3", "spandrel1.inner" to "#F9F3E3", "sub_lancet.field0" to "#F9E3E8", "sub_lancet.field1" to "#FFF0F1", "arch_spandrel" to "#F5D4DE", "head_core" to "#FAF5F9", "head_lune" to "#F5C4D0", "spandrel1.outer" to "#F5C4D0", "lancet2.inner" to "#F5D4DE", "lancet2.middle" to "#F5D4DE", "lancet2.head" to "#F5D4DE", "h2_core" to "#FAF5F9", "spandrel2" to "#F5D4DE"))),
            Triple("ROSE_A-R2-ivoire-rose-cristal-argent", "A", a("Rose Laetare — A-R2 ivoire et rose cristal, accents argentés (étape 14)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#F2E8CE", "oculus.oc_out" to "#F2E8CE", "oc_lancet" to "#F9F3E3", "spandrel1.inner" to "#F9F3E3", "sub_lancet.field0" to "#F9E3E8", "sub_lancet.field1" to "#FFF0F1", "arch_spandrel" to "#F5D4DE", "head_core" to "#B8BEC5", "head_lune" to "#F5C4D0", "spandrel1.outer" to "#F5C4D0", "lancet2.inner" to "#F5D4DE", "lancet2.middle" to "#F5D4DE", "lancet2.head" to "#F5D4DE", "h2_core" to "#B8BEC5", "spandrel2" to "#F5D4DE"))),
            Triple("ROSE_A-R3-rose-plus-present-argent", "A", a("Rose Laetare — A-R3 rose plus présent, accents argentés (étape 14)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#F2E8CE", "oculus.oc_out" to "#F2E8CE", "oc_lancet" to "#F9F3E3", "spandrel1.inner" to "#F9F3E3", "sub_lancet.field0" to "#F5D4DE", "sub_lancet.field1" to "#F9E3E8", "arch_spandrel" to "#F5C4D0", "head_core" to "#B8BEC5", "head_lune" to "#EFA5BA", "spandrel1.outer" to "#EFA5BA", "lancet2.inner" to "#F5D4DE", "lancet2.middle" to "#F5D4DE", "lancet2.head" to "#F5D4DE", "h2_core" to "#B8BEC5", "spandrel2" to "#F5C4D0"))),
            Triple("ROSE_A-G4-rubis-architectural", "A", a("Grenat et or — A-G4 rubis architectural (étape 14)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#740D3F", "oculus.oc_out" to "#F4D489", "oc_lancet" to "#F9F3E3", "spandrel1.inner" to "#3D041F", "sub_lancet.field0" to "#9D2453", "sub_lancet.field1" to "#C33E64", "arch_spandrel" to "#740D3F", "head_core" to "#DBA325", "head_lune" to "#3D041F", "spandrel1.outer" to "#5D192B", "lancet2.inner" to "#8A1B4C", "lancet2.middle" to "#8A1B4C", "lancet2.head" to "#8A1B4C", "h2_core" to "#F4D489", "spandrel2" to "#3D041F"))),
            Triple("ROSE_A-G5-joaillerie-champagne", "A", a("Grenat et or — A-G5 joaillerie grenat et champagne (étape 14)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#F4D489", "oculus.oc_out" to "#740D3F", "oc_lancet" to "#F8EED5", "spandrel1.inner" to "#DBA325", "sub_lancet.field0" to "#F2E8CE", "sub_lancet.field1" to "#F7E3B0", "arch_spandrel" to "#9D2453", "head_core" to "#F4D489", "head_lune" to "#740D3F", "spandrel1.outer" to "#3D041F", "lancet2.inner" to "#740D3F", "lancet2.middle" to "#740D3F", "lancet2.head" to "#740D3F", "h2_core" to "#DBA325", "spandrel2" to "#5D192B"))),
            Triple("ROSE_A-G6-fleur-de-rubis", "A", a("Grenat et or — A-G6 fleur de rubis (étape 14)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#740D3F", "oculus.oc_out" to "#F7E3B0", "oc_lancet" to "#C33E64", "spandrel1.inner" to "#740D3F", "sub_lancet.field0" to "#BA365F", "sub_lancet.field1" to "#C33E64", "arch_spandrel" to "#8A1B4C", "head_core" to "#DBA325", "head_lune" to "#3D041F", "spandrel1.outer" to "#F9F3E3", "lancet2.inner" to "#F9F3E3", "lancet2.middle" to "#F9F3E3", "lancet2.head" to "#F9F3E3", "h2_core" to "#F7E3B0", "spandrel2" to "#F9F3E3"))),
            Triple("ROSE_A-G7-contemporain-rayons", "A", a("Grenat et or — A-G7 vitrail contemporain, rayons continus (étape 14)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#3D041F", "oculus.oc_out" to "#F4D489", "oc_lancet" to "#F9F3E3", "spandrel1.inner" to "#7C1F42", "sub_lancet.field0" to "#9D2453", "sub_lancet.field1" to "#9D2453", "arch_spandrel" to "#F2E8CE", "head_core" to "#DBA325", "head_lune" to "#740D3F", "spandrel1.outer" to "#F9F3E3", "lancet2.inner" to "#9D2453", "lancet2.middle" to "#9D2453", "lancet2.head" to "#9D2453", "h2_core" to "#F4D489", "spandrel2" to "#3D041F"))))
    }

    /** Rose Laetare pour A, étape 15 (3 déc. 2026). Laetitia lève ses règles
     *  (couronne unie, pas d'alternance) pour laisser plus de liberté ; pas
     *  de lumière directionnelle tant que la palette n'est pas trouvée.
     *  Brief de l'autre IA : une vraie palette de roses aux fonctions
     *  distinctes, entre le rose clair et le grenat : rose Laetare #EFA5BA,
     *  rose lumière #F5C4D0, framboise #D85B86 (0,64 / 0,16), rose rubis
     *  #C94475 (0,59 / 0,17) ; grenat #740D3F et #4F0329 ; ivoire #F2E8CE et
     *  blanc rosé #FFF0F1 ; or #E8BE5A et #F4D489, serti dans le grenat ou
     *  contre l'ivoire. Alternances structurées seulement, par travée
     *  (altQualifiers : une paire de lancettes sur deux, d'un lobe à l'autre ;
     *  un pétale sur deux autour de l'oculus), symétriques.
     *  N1 joaillière, N2 architecturale, N3 florale précieuse, N4 rubis et
     *  rose. N1c : N1 avec framboise et rubis plus chauds (#D25577, #C33E64,
     *  teinte 6 à 7°, ceux de A-R et A-T1), pour juger le fuchsia. S,
     *  proposition de Claude : aucune alternance, une échelle continue de
     *  roses comme les A validées des autres familles (clair au cœur,
     *  #F5C4D0 et #EFA5BA, puis #D25577, #C33E64, #9D2453 dans la couronne,
     *  grenat au bord). Centre : hostie ivoire sertie de grenat, sans cœur
     *  doré. L'or ne touche aucun rose clair (vérifié) : là où les lobes sont
     *  rose clair, les trèfles des médaillons sont nacrés #FAF5F9. */
    val ROSE_ABX_PISTES_15: List<Triple<String, String, RosacePalette>> by lazy {
        fun a(nom: String, z: Map<String, String>) = roseOf(ROUGE_A_4NOV, nom).copy(lightAmount = 0.0, starLight = 0.0,
            goldLight = 0.0, altQualifiers = z.keys.any { it.endsWith("#alt") }, overrides = z.mapValues { c(it.value) })
        listOf(
            Triple("ROSE_A-N1-joailliere", "A", a("Rose Laetare — A-N1 rose joaillière (étape 15)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#740D3F", "oculus.oc_out" to "#4F0329", "oc_lancet" to "#EFA5BA", "spandrel1.inner" to "#4F0329", "sub_lancet.field0" to "#F5C4D0", "sub_lancet.field1" to "#F5C4D0", "arch_spandrel" to "#C94475", "head_core" to "#E8BE5A", "head_lune" to "#740D3F", "spandrel1.outer" to "#740D3F", "lancet2.inner" to "#EFA5BA", "lancet2.middle" to "#EFA5BA", "lancet2.head" to "#D85B86", "h2_core" to "#740D3F", "spandrel2" to "#740D3F", "oc_lancet#alt" to "#D85B86", "sub_lancet.field0#alt" to "#EFA5BA", "sub_lancet.field1#alt" to "#EFA5BA", "lancet2.inner#alt" to "#F5C4D0", "lancet2.middle#alt" to "#F5C4D0", "lancet2.head#alt" to "#C94475"))),
            Triple("ROSE_A-N1c-joailliere-roses-chauds", "A", a("Rose Laetare — A-N1c rose joaillière, framboise et rubis plus chauds (étape 15)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#740D3F", "oculus.oc_out" to "#4F0329", "oc_lancet" to "#EFA5BA", "spandrel1.inner" to "#4F0329", "sub_lancet.field0" to "#F5C4D0", "sub_lancet.field1" to "#F5C4D0", "arch_spandrel" to "#C33E64", "head_core" to "#E8BE5A", "head_lune" to "#740D3F", "spandrel1.outer" to "#740D3F", "lancet2.inner" to "#EFA5BA", "lancet2.middle" to "#EFA5BA", "lancet2.head" to "#D25577", "h2_core" to "#740D3F", "spandrel2" to "#740D3F", "oc_lancet#alt" to "#D25577", "sub_lancet.field0#alt" to "#EFA5BA", "sub_lancet.field1#alt" to "#EFA5BA", "lancet2.inner#alt" to "#F5C4D0", "lancet2.middle#alt" to "#F5C4D0", "lancet2.head#alt" to "#C33E64"))),
            Triple("ROSE_A-N2-architecturale", "A", a("Rose Laetare — A-N2 rose architecturale contemporaine (étape 15)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#C94475", "oculus.oc_out" to "#740D3F", "oc_lancet" to "#C94475", "spandrel1.inner" to "#4F0329", "sub_lancet.field0" to "#EFA5BA", "sub_lancet.field1" to "#EFA5BA", "arch_spandrel" to "#F5C4D0", "head_core" to "#FAF5F9", "head_lune" to "#740D3F", "spandrel1.outer" to "#4F0329", "lancet2.inner" to "#EFA5BA", "lancet2.middle" to "#EFA5BA", "lancet2.head" to "#C94475", "h2_core" to "#740D3F", "spandrel2" to "#4F0329", "oc_lancet#alt" to "#F2E8CE", "lancet2.head#alt" to "#740D3F"))),
            Triple("ROSE_A-N3-florale-precieuse", "A", a("Rose Laetare — A-N3 rose florale précieuse (étape 15)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#740D3F", "oculus.oc_out" to "#4F0329", "oc_lancet" to "#D85B86", "spandrel1.inner" to "#740D3F", "sub_lancet.field0" to "#C94475", "sub_lancet.field1" to "#D85B86", "arch_spandrel" to "#EFA5BA", "head_core" to "#FAF5F9", "head_lune" to "#740D3F", "spandrel1.outer" to "#4F0329", "lancet2.inner" to "#F5C4D0", "lancet2.middle" to "#F5C4D0", "lancet2.head" to "#EFA5BA", "h2_core" to "#740D3F", "spandrel2" to "#740D3F", "oc_lancet#alt" to "#EFA5BA", "lancet2.middle#alt" to "#EFA5BA"))),
            Triple("ROSE_A-N4-rubis-et-rose", "A", a("Rose Laetare — A-N4 rubis et rose (étape 15)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#740D3F", "oculus.oc_out" to "#4F0329", "oc_lancet" to "#F5C4D0", "spandrel1.inner" to "#4F0329", "sub_lancet.field0" to "#EFA5BA", "sub_lancet.field1" to "#EFA5BA", "arch_spandrel" to "#D85B86", "head_core" to "#E8BE5A", "head_lune" to "#740D3F", "spandrel1.outer" to "#C94475", "lancet2.inner" to "#D85B86", "lancet2.middle" to "#D85B86", "lancet2.head" to "#C94475", "h2_core" to "#F4D489", "spandrel2" to "#4F0329", "lancet2.head#alt" to "#740D3F"))),
            Triple("ROSE_A-S-echelle-continue", "A", a("Rose Laetare — A-S échelle continue, proposition de Claude (étape 15)", mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#740D3F", "oculus.oc_out" to "#4F0329", "oc_lancet" to "#FFF0F1", "spandrel1.inner" to "#4F0329", "sub_lancet.field0" to "#F5C4D0", "sub_lancet.field1" to "#FFF0F1", "arch_spandrel" to "#EFA5BA", "head_core" to "#FAF5F9", "head_lune" to "#740D3F", "spandrel1.outer" to "#740D3F", "lancet2.inner" to "#D25577", "lancet2.middle" to "#C33E64", "lancet2.head" to "#9D2453", "h2_core" to "#E8BE5A", "spandrel2" to "#740D3F"))))
    }

    /** Rose Laetare pour A, étape 16 (3 déc. 2026). Hypothèse : les A roses
     *  des étapes 3 à 15, rendues à plat (une couleur par zone, sans lumière),
     *  paraissent « coloriées » ; les A validées ont toutes une variation par
     *  pièce (lumière directionnelle, dégradé bord-cœur, ou crans #lit/#shade).
     *  NA1 à NA3, demande de Laetitia : la A de Noël validée (NOEL_A, aussi
     *  claire) transposée en rose, pièce par pièce, avec ses crans #lit et
     *  #shade : blanc #FFFFFF conservé, ivoires changés en roses de même
     *  clarté (#F5F1E7 → #FAEEF1, #E7D9B9 → #F5CED9, #E8D6A6 → #F5C4D0,
     *  #E6CF91 → #F1BCCB, #DCCB9F → #EFBCCA). Les ors de Noël (#E8BE5A,
     *  #D9A441, #B88935) sont conservés (NA1), changés en rubis (NA2 :
     *  #EFA5BA, #C33E64, #9D2453) ou en grenat (NA3 : #C33E64, #740D3F,
     *  #740D3F). Pierre #D9DAD6, plombs #12080C.
     *  Tests de rendu sur des palettes existantes : A-S (étape 15) avec
     *  lumière 24, A-T3 (étape 13, lumière 20), A mariale transposée avec
     *  lumière 24 (étape 8). */
    val ROSE_ABX_PISTES_16: List<Triple<String, String, RosacePalette>> by lazy {
        val s15 = ROSE_ABX_PISTES_15.first { it.first == "ROSE_A-S-echelle-continue" }.third
        listOf(
            Triple("ROSE_A-NA1-noel-transposee-or", "A", NOEL_A.copy(name = "Rose Laetare — A-NA1 Noël transposée, accents or conservés (étape 16)", outer = c("#FAEEF1") to c("#FAEEF1"), middle = c("#FAEEF1") to c("#FAEEF1"), centre = c("#E8BE5A") to c("#F5CED9"), deep = c("#F5C4D0"), deepBig = c("#F1BCCB"), accent = c("#FAEEF1"), gold = c("#B88935"), cross = c("#FFFFFF"), veryPale = c("#F5C4D0"), stone = c("#D9DAD6"), lead = c("#12080C"), leadFine = c("#12080C"), overrides = mapOf("lancet2.inner" to c("#FFFFFF"), "lancet2.inner#shade" to c("#FAEEF1"), "lancet2.middle" to c("#FAEEF1"), "lancet2.middle#lit" to c("#FFFFFF"), "lancet2.head" to c("#F5CED9"), "lancet2.head#lit" to c("#FAEEF1"), "spandrel2" to c("#EFBCCA"), "spandrel2#lit" to c("#F5C4D0"), "sub_lancet.field0" to c("#FAEEF1"), "sub_lancet.field0#lit" to c("#FFFFFF"), "sub_lancet.field1" to c("#F5CED9"), "sub_lancet.field1#lit" to c("#FAEEF1"), "head_lune" to c("#F5C4D0"), "head_lune#lit" to c("#F1BCCB"), "arch_spandrel" to c("#FAEEF1"), "arch_spandrel#lit" to c("#FFFFFF"), "spandrel1.outer" to c("#F1BCCB"), "spandrel1.outer#lit" to c("#F5C4D0"), "spandrel1.inner" to c("#E8BE5A"), "oc_lancet" to c("#FAEEF1"), "head_core" to c("#D9A441")))),
            Triple("ROSE_A-NA2-noel-transposee-rubis", "A", NOEL_A.copy(name = "Rose Laetare — A-NA2 Noël transposée, accents rubis (étape 16)", outer = c("#FAEEF1") to c("#FAEEF1"), middle = c("#FAEEF1") to c("#FAEEF1"), centre = c("#EFA5BA") to c("#F5CED9"), deep = c("#F5C4D0"), deepBig = c("#F1BCCB"), accent = c("#FAEEF1"), gold = c("#9D2453"), cross = c("#FFFFFF"), veryPale = c("#F5C4D0"), stone = c("#D9DAD6"), lead = c("#12080C"), leadFine = c("#12080C"), overrides = mapOf("lancet2.inner" to c("#FFFFFF"), "lancet2.inner#shade" to c("#FAEEF1"), "lancet2.middle" to c("#FAEEF1"), "lancet2.middle#lit" to c("#FFFFFF"), "lancet2.head" to c("#F5CED9"), "lancet2.head#lit" to c("#FAEEF1"), "spandrel2" to c("#EFBCCA"), "spandrel2#lit" to c("#F5C4D0"), "sub_lancet.field0" to c("#FAEEF1"), "sub_lancet.field0#lit" to c("#FFFFFF"), "sub_lancet.field1" to c("#F5CED9"), "sub_lancet.field1#lit" to c("#FAEEF1"), "head_lune" to c("#F5C4D0"), "head_lune#lit" to c("#F1BCCB"), "arch_spandrel" to c("#FAEEF1"), "arch_spandrel#lit" to c("#FFFFFF"), "spandrel1.outer" to c("#F1BCCB"), "spandrel1.outer#lit" to c("#F5C4D0"), "spandrel1.inner" to c("#EFA5BA"), "oc_lancet" to c("#FAEEF1"), "head_core" to c("#C33E64")))),
            Triple("ROSE_A-NA3-noel-transposee-grenat", "A", NOEL_A.copy(name = "Rose Laetare — A-NA3 Noël transposée, accents grenat (étape 16)", outer = c("#FAEEF1") to c("#FAEEF1"), middle = c("#FAEEF1") to c("#FAEEF1"), centre = c("#C33E64") to c("#F5CED9"), deep = c("#F5C4D0"), deepBig = c("#F1BCCB"), accent = c("#FAEEF1"), gold = c("#740D3F"), cross = c("#FFFFFF"), veryPale = c("#F5C4D0"), stone = c("#D9DAD6"), lead = c("#12080C"), leadFine = c("#12080C"), overrides = mapOf("lancet2.inner" to c("#FFFFFF"), "lancet2.inner#shade" to c("#FAEEF1"), "lancet2.middle" to c("#FAEEF1"), "lancet2.middle#lit" to c("#FFFFFF"), "lancet2.head" to c("#F5CED9"), "lancet2.head#lit" to c("#FAEEF1"), "spandrel2" to c("#EFBCCA"), "spandrel2#lit" to c("#F5C4D0"), "sub_lancet.field0" to c("#FAEEF1"), "sub_lancet.field0#lit" to c("#FFFFFF"), "sub_lancet.field1" to c("#F5CED9"), "sub_lancet.field1#lit" to c("#FAEEF1"), "head_lune" to c("#F5C4D0"), "head_lune#lit" to c("#F1BCCB"), "arch_spandrel" to c("#FAEEF1"), "arch_spandrel#lit" to c("#FFFFFF"), "spandrel1.outer" to c("#F1BCCB"), "spandrel1.outer#lit" to c("#F5C4D0"), "spandrel1.inner" to c("#C33E64"), "oc_lancet" to c("#FAEEF1"), "head_core" to c("#740D3F")))),
            Triple("ROSE_A-S-lumiere-24", "A", s15.copy(name = "Rose Laetare — A-S échelle continue, lumière 24 (étape 16)", lightAmount = 24.0)),
            ROSE_ABX_PISTES_13.first { it.first == "ROSE_A-T3-lumiere-20" },
            ROSE_ABX_PISTES_8.first { it.first == "ROSE_A-M-mariale-transposee-lumiere" })
    }

    /** Rose Laetare pour A, étape 17 (3 déc. 2026) : variations sur A-T3 (la
     *  A rouge transposée en grenat, lumière 20), première A où Laetitia voit
     *  « l'effet wow ». Base commune : T3 (depuisRouge sur ROUGE_A_4NOV,
     *  lumière 20, pierre #D9DAD6, plombs #12080C), puis :
     *  (1) couronne étagée : bas des grandes lancettes rubis lumineux #BA365F
     *  (0,54), milieu rubis foncé #8A1B4C (0,43), tête grenat profond #5A1032
     *  (0,32), bord #3D041F (0,24) ; écart de 0,22 au lieu de 0,09 ;
     *  (2) centre sans marguerite : oculus grenat #740D3F autour de l'hostie,
     *  anneau extérieur rose cristal #F5D4DE, pétales de l'oculus de la même
     *  teinte que le corps des lancettes rayonnantes (un seul rayonnement) ;
     *  (3) W3 plus claire, avec le rose cristal de B1 ;
     *  (4) accents nacrés au lieu de l'or : trèfles des têtes nacre #FAF5F9,
     *  trèfles des médaillons des lobes perle #E8E2EA (W2 à W5) ; puis, sur la
     *  base de W2, une seule matière d'accent à la place de l'or : nacre
     *  (W2n), perle (W2p), rose cristal #F5D4DE (W2r) ;
     *  (5) pistes de Claude : W4, ombre adoucie (lightShadow 0,5 : le haut
     *  s'éclaircit autant, le bas s'assombrit deux fois moins) ; W5,
     *  rayonnement (dégradé bord-cœur de la mariale, chaque zone un cran plus
     *  claire vers le centre, de r 0,92 à 0,30). */
    val ROSE_ABX_PISTES_17: List<Triple<String, String, RosacePalette>> by lazy {
        val t3 = ROSE_ABX_PISTES_13.first { it.first == "ROSE_A-T3-lumiere-20" }.third
        fun w(nom: String, z: Map<String, String>, shadow: Double = 1.0) =
            t3.copy(name = nom, lightShadow = shadow, overrides = t3.overrides + z.mapValues { c(it.value) })
        val couronne = mapOf("lancet2.inner" to "#BA365F", "lancet2.middle" to "#8A1B4C", "lancet2.head" to "#5A1032", "spandrel2" to "#3D041F")
        val centre = mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#740D3F", "oculus.oc_out" to "#F5D4DE",
            "oc_lancet" to "#BA365F", "sub_lancet.field0" to "#BA365F", "sub_lancet.field1" to "#9D2453")
        val perles = mapOf("h2_core" to "#FAF5F9", "head_core" to "#E8E2EA")
        val w2 = couronne + centre + perles
        val w3 = mapOf("oculus.core" to "#F2E8CE", "oculus.oc_in" to "#740D3F", "oculus.oc_out" to "#FAF5F9",
            "oc_lancet" to "#F5D4DE", "sub_lancet.field0" to "#F5D4DE", "sub_lancet.field1" to "#EFA5BA", "spandrel1.inner" to "#740D3F",
            "arch_spandrel" to "#8A1B4C", "head_lune" to "#5A1032", "spandrel1.outer" to "#5A1032",
            "lancet2.inner" to "#F5D4DE", "lancet2.middle" to "#C33E64", "lancet2.head" to "#771242", "spandrel2" to "#4F0329") + perles
        val p2 = w("Rose Laetare — A-W2 couronne étagée, accents perle (étape 17)", w2)
        val clair = mapOf("lancet2.inner" to "#E2839F", "lancet2.middle" to "#BA365F", "lancet2.head" to "#771242", "spandrel2" to "#5A1032",
            "oc_lancet" to "#F5D4DE", "sub_lancet.field0" to "#F5D4DE", "sub_lancet.field1" to "#EFA5BA",
            "arch_spandrel" to "#9D2453", "spandrel1.outer" to "#771242", "oculus.oc_out" to "#FAF5F9")
        listOf(
            Triple("ROSE_A-W1-couronne-etagee-or", "A", w("Rose Laetare — A-W1 couronne étagée, centre sans marguerite, or (étape 17)", couronne + centre)),
            Triple("ROSE_A-W2-couronne-etagee-perle", "A", p2),
            Triple("ROSE_A-W3-claire-rose-cristal", "A", w("Rose Laetare — A-W3 plus claire, rose cristal, accents perle (étape 17)", w3)),
            Triple("ROSE_A-W4-ombre-adoucie", "A", w("Rose Laetare — A-W4 = W2, ombre adoucie (étape 17)", w2, 0.5)),
            Triple("ROSE_A-W5-rayonnement", "A", p2.copy(name = "Rose Laetare — A-W5 = W2, rayonnement bord-cœur (étape 17)",
                inner = p2.copy(name = "Rose Laetare — A-W5 (cœur)", overrides = p2.overrides + clair.mapValues { c(it.value) }),
                gradientStart = 0.92, gradientEnd = 0.30)),
            Triple("ROSE_A-W2n-accents-nacre", "A", w("Rose Laetare — A-W2n = W2, tous les accents nacre (étape 17)",
                couronne + centre + mapOf("h2_core" to "#FAF5F9", "head_core" to "#FAF5F9"))),
            Triple("ROSE_A-W2p-accents-perle", "A", w("Rose Laetare — A-W2p = W2, tous les accents perle (étape 17)",
                couronne + centre + mapOf("h2_core" to "#E8E2EA", "head_core" to "#E8E2EA"))),
            Triple("ROSE_A-W2r-accents-rose-cristal", "A", w("Rose Laetare — A-W2r = W2, accents rose cristal à la place de l'or (étape 17)",
                couronne + centre + mapOf("h2_core" to "#F5D4DE", "head_core" to "#F5D4DE"))),
            ROSE_ABX_PISTES_13.first { it.first == "ROSE_A-T3-lumiere-20" })
    }

    /** Rose Laetare pour A, étape 18 (3 déc. 2026), demandes de Laetitia sur
     *  la base de W1 (T3, couronne étagée, lumière 20, accents or) :
     *  (1) fleur de l'oculus d'une seule teinte (les 12 pièces autour de
     *  l'hostie) : grenat #740D3F (X1), rose cristal #F5D4DE (X2), or pâle
     *  #F4D489 (X3) ; hostie ivoire #F2E8CE ;
     *  (2) pétales de l'oculus en tourbillon (twistQualifiers) : rose cristal
     *  #F5D4DE sur les axes, puis #C33E64 et #8A1B4C en alternance tournante,
     *  inversée d'un quadrant à l'autre (X3 : pétales des axes en grenat, pour
     *  que l'or pâle ne touche pas le rose cristal) ;
     *  (3) lancettes rayonnantes en contre-change : corps #EFA5BA et tête
     *  #9D2453 d'un côté de chaque travée, l'inverse de l'autre côté, sens
     *  inversé d'un quadrant à l'autre ;
     *  accents or #E8BE5A (Laetitia : la nacre, la perle et le rose cristal
     *  fonctionnent moins bien que la chaleur de l'or). */
    val ROSE_ABX_PISTES_18: List<Triple<String, String, RosacePalette>> by lazy {
        val w1 = ROSE_ABX_PISTES_17.first { it.first == "ROSE_A-W1-couronne-etagee-or" }.third
        fun x(nom: String, fleur: String) = w1.copy(name = nom, twistQualifiers = true, overrides = w1.overrides + mapOf(
            "oculus.core" to "#F2E8CE", "oculus.oc_in" to fleur, "oculus.oc_out" to fleur,
            "oc_lancet#axe" to "#F5D4DE", "oc_lancet#tw" to "#C33E64", "oc_lancet" to "#8A1B4C",
            "sub_lancet.field0" to "#EFA5BA", "sub_lancet.field1" to "#9D2453",
            "sub_lancet.field0#tw" to "#9D2453", "sub_lancet.field1#tw" to "#EFA5BA").mapValues { c(it.value) })
        listOf(
            Triple("ROSE_A-X1-fleur-grenat", "A", x("Rose Laetare — A-X1 fleur grenat, tourbillons (étape 18)", "#740D3F")),
            Triple("ROSE_A-X2-fleur-rose-cristal", "A", x("Rose Laetare — A-X2 fleur rose cristal, tourbillons (étape 18)", "#F5D4DE")),
            Triple("ROSE_A-X3-fleur-or-pale", "A", x("Rose Laetare — A-X3 fleur or pâle, tourbillons (étape 18)", "#F4D489").let {
                it.copy(overrides = it.overrides + ("oc_lancet#axe" to c("#740D3F"))) }),
            ROSE_ABX_PISTES_17.first { it.first == "ROSE_A-W1-couronne-etagee-or" },
            ROSE_ABX_PISTES_13.first { it.first == "ROSE_A-T3-lumiere-20" })
    }

    /** Rose Laetare pour A, étape 19 (3 déc. 2026), précisions de Laetitia :
     *  toute la fleur de l'oculus d'une seule teinte, hostie comprise (13
     *  pièces) ; pétales autour de l'oculus : ceux de 12 h, 3 h, 6 h et 9 h
     *  foncés (croix discrète), les huit autres clairs, en tourbillon entre
     *  rose cristal #F5D4DE et rose Laetare #EFA5BA ; lancettes rayonnantes :
     *  contre-change de l'étape 18 refusé (lecture phallique) ; désormais
     *  chaque lancette d'une seule teinte, corps et tête identiques (règle :
     *  jamais de tête d'une autre teinte que le corps). Base W1 (couronne
     *  étagée, lumière 20, accents or).
     *  Y1 : fleur grenat #740D3F, croix grenat (prolongée par la fleur).
     *  Y2 : fleur rose cristal #F5D4DE, croix grenat.
     *  Y3 : fleur or pâle #F4D489, croix framboise #C33E64 (l'or pâle touche
     *  les pétales clairs). Lancettes rubis #BA365F unies (Y1 à Y3).
     *  Y4 : Y1, lancettes en tourbillon de lancettes entières (#BA365F et
     *  #9D2453, sans contraste entre corps et tête). */
    val ROSE_ABX_PISTES_19: List<Triple<String, String, RosacePalette>> by lazy {
        val w1 = ROSE_ABX_PISTES_17.first { it.first == "ROSE_A-W1-couronne-etagee-or" }.third
        fun y(nom: String, fleur: String, croix: String, lancette: String = "#BA365F", lancetteTw: String = lancette) =
            w1.copy(name = nom, twistQualifiers = true, overrides = w1.overrides + mapOf(
                "oculus.core" to fleur, "oculus.oc_in" to fleur, "oculus.oc_out" to fleur,
                "oc_lancet#axe" to croix, "oc_lancet#tw" to "#F5D4DE", "oc_lancet" to "#EFA5BA",
                "sub_lancet.field0" to lancette, "sub_lancet.field1" to lancette,
                "sub_lancet.field0#tw" to lancetteTw, "sub_lancet.field1#tw" to lancetteTw).mapValues { c(it.value) })
        listOf(
            Triple("ROSE_A-Y1-fleur-grenat-croix-grenat", "A", y("Rose Laetare — A-Y1 fleur grenat, croix grenat (étape 19)", "#740D3F", "#740D3F")),
            Triple("ROSE_A-Y2-fleur-rose-cristal-croix-grenat", "A", y("Rose Laetare — A-Y2 fleur rose cristal, croix grenat (étape 19)", "#F5D4DE", "#740D3F")),
            Triple("ROSE_A-Y3-fleur-or-pale-croix-framboise", "A", y("Rose Laetare — A-Y3 fleur or pâle, croix framboise (étape 19)", "#F4D489", "#C33E64")),
            Triple("ROSE_A-Y4-fleur-grenat-lancettes-tourbillon", "A", y("Rose Laetare — A-Y4 = Y1, lancettes entières en tourbillon (étape 19)",
                "#740D3F", "#740D3F", "#BA365F", "#9D2453")))
    }

    /** Rose Laetare pour A, étape 20 (4 déc. 2026), avis de Laetitia sur
     *  l'étape 19 : fleur de l'oculus (13 pièces) en rose cristal #F5D4DE ou
     *  en or pâle #F4D489 ; petits écoinçons autour des pétales (anneau) en
     *  grenat #740D3F, pour détacher la fleur ; pétales comme Y3 (croix
     *  framboise #C33E64, les autres en tourbillon #F5D4DE / #EFA5BA) ;
     *  teintes des lancettes jugées « ternes, voire vieillottes », remplacées
     *  par une gamme « rubellite » plus saturée (teinte 2 à 3°, saturation
     *  0,17 à 0,20) : #E35D88 (0,66), #CE2D6C (0,57), #A41253 (0,47),
     *  #70083E (0,36), #450426 (0,26) ; lancettes rayonnantes animées par
     *  une croix graduée (crossQualifiers) : sombre sur les axes, prolongeant
     *  la croix des pétales, claire vers les diagonales (Z1, Z2, Z4), ou
     *  l'inverse (Z3) ; Z5 : lancettes unies (témoin). Lumière 20, or #E8BE5A. */
    val ROSE_ABX_PISTES_20: List<Triple<String, String, RosacePalette>> by lazy {
        val w1 = ROSE_ABX_PISTES_17.first { it.first == "ROSE_A-W1-couronne-etagee-or" }.third
        val sombre = Triple("#A41253", "#CE2D6C", "#E35D88")
        val claire = Triple("#E35D88", "#CE2D6C", "#A41253")
        val unie = Triple("#CE2D6C", "#CE2D6C", "#CE2D6C")
        val couronne = listOf("#CE2D6C", "#A41253", "#70083E", "#450426")
        val couronneLumineuse = listOf("#E35D88", "#CE2D6C", "#A41253", "#70083E")
        fun z(nom: String, fleur: String, lancettes: Triple<String, String, String>, cour: List<String> = couronne): RosacePalette {
            val m = mutableMapOf("oculus.core" to fleur, "oculus.oc_in" to fleur, "oculus.oc_out" to fleur, "spandrel1.inner" to "#740D3F",
                "oc_lancet#axe" to "#C33E64", "oc_lancet#tw" to "#F5D4DE", "oc_lancet" to "#EFA5BA",
                "lancet2.inner" to cour[0], "lancet2.middle" to cour[1], "lancet2.head" to cour[2], "spandrel2" to cour[3],
                "arch_spandrel" to "#70083E", "spandrel1.outer" to "#70083E", "head_lune" to "#450426")
            for (t in listOf("sub_lancet.field0", "sub_lancet.field1")) {
                m[t] = lancettes.second; m["$t#axe"] = lancettes.first; m["$t#mid"] = lancettes.second; m["$t#diag"] = lancettes.third }
            return w1.copy(name = nom, twistQualifiers = true, crossQualifiers = true, overrides = w1.overrides + m.mapValues { c(it.value) })
        }
        listOf(
            Triple("ROSE_A-Z1-cristal-rubellite-croix-sombre", "A", z("Rose Laetare — A-Z1 fleur rose cristal, rubellite, croix sombre (étape 20)", "#F5D4DE", sombre)),
            Triple("ROSE_A-Z2-or-pale-rubellite-croix-sombre", "A", z("Rose Laetare — A-Z2 fleur or pâle, rubellite, croix sombre (étape 20)", "#F4D489", sombre)),
            Triple("ROSE_A-Z3-cristal-rubellite-croix-claire", "A", z("Rose Laetare — A-Z3 fleur rose cristal, rubellite, croix claire (étape 20)", "#F5D4DE", claire)),
            Triple("ROSE_A-Z4-cristal-rubellite-lumineuse", "A", z("Rose Laetare — A-Z4 fleur rose cristal, rubellite lumineuse, croix sombre (étape 20)", "#F5D4DE", sombre, couronneLumineuse)),
            Triple("ROSE_A-Z5-cristal-rubellite-lancettes-unies", "A", z("Rose Laetare — A-Z5 fleur rose cristal, rubellite, lancettes unies (étape 20)", "#F5D4DE", unie)))
    }

    /** Rose Laetare pour A, étape 21 (4 déc. 2026), demandes de Laetitia :
     *  oculus : fleur (cœur et six pétales) rose cristal #F5D4DE, anneau qui
     *  l'entoure (oculus.oc_out, six pièces) en grenat #740D3F ; pétales
     *  autour comme Y3 (croix framboise #C33E64, les autres en tourbillon
     *  #F5D4DE / #EFA5BA) ; lancettes rayonnantes en dégradé, chacune d'une
     *  seule teinte, du rose cristal #F5D4DE (en haut) au framboise #C33E64
     *  (en bas), interpolé en OKLab : 12 crans en miroir (gradLancets 1) ou
     *  24 crans en spirale (gradLancets 2, version V5). Quatre dominantes pour
     *  la couronne (rubellite abandonnée) : V1 grenat, V2 framboise, V3 rose
     *  Laetare, V4 rose cristal. Base W1 : lumière 20, accents or. */
    private val degrade12 = listOf("#F5D4DE", "#F2C7D4", "#EEBAC9", "#EAADBE", "#E6A0B3", "#E293A8", "#DD859D", "#D87892", "#D36B86", "#CE5D7B", "#C94E70", "#C33E64")
    private val degrade24 = listOf("#F5D4DE", "#F3CED9", "#F2C7D4", "#F0C1CF", "#EEBBCA", "#ECB5C5", "#EBAFC0", "#E9A8BA", "#E7A2B5", "#E59CB0", "#E395AB", "#E18FA5", "#DE89A0", "#DC839B", "#DA7C95", "#D87690", "#D56F8A", "#D36985", "#D06280", "#CE5B7A", "#CB5475", "#C84D6F", "#C6466A", "#C33E64")
    val ROSE_ABX_PISTES_21: List<Triple<String, String, RosacePalette>> by lazy {
        val w1 = ROSE_ABX_PISTES_17.first { it.first == "ROSE_A-W1-couronne-etagee-or" }.third
        fun v(nom: String, couronne: List<String>, lobes: String, ecoincons: String, mode: Int = 1): RosacePalette {
            val m = mutableMapOf("oculus.core" to "#F5D4DE", "oculus.oc_in" to "#F5D4DE", "oculus.oc_out" to "#740D3F",
                "spandrel1.inner" to "#740D3F", "oc_lancet#axe" to "#C33E64", "oc_lancet#tw" to "#F5D4DE", "oc_lancet" to "#EFA5BA",
                "lancet2.inner" to couronne[0], "lancet2.middle" to couronne[1], "lancet2.head" to couronne[2], "spandrel2" to couronne[3],
                "arch_spandrel" to lobes, "spandrel1.outer" to ecoincons, "head_lune" to "#4F0329")
            val d = if (mode == 1) degrade12 else degrade24
            for (t in listOf("sub_lancet.field0", "sub_lancet.field1")) {
                m[t] = d[d.size / 2]
                d.forEachIndexed { k, h -> m["$t#g" + k.toString().padStart(2, '0')] = h } }
            return w1.copy(name = nom, twistQualifiers = true, crossQualifiers = false, gradLancets = mode,
                overrides = w1.overrides + m.mapValues { c(it.value) })
        }
        val grenat = listOf("#740D3F", "#5A1032", "#4F0329", "#3D041F")
        listOf(
            Triple("ROSE_A-V1-grenat", "A", v("Rose Laetare — A-V1 dominante grenat, lancettes en dégradé (étape 21)", grenat, "#5A1032", "#4F0329")),
            Triple("ROSE_A-V2-framboise", "A", v("Rose Laetare — A-V2 dominante framboise, lancettes en dégradé (étape 21)",
                listOf("#C33E64", "#9D2453", "#740D3F", "#4F0329"), "#740D3F", "#5A1032")),
            Triple("ROSE_A-V3-rose-laetare", "A", v("Rose Laetare — A-V3 dominante rose Laetare, lancettes en dégradé (étape 21)",
                listOf("#EFA5BA", "#9D2453", "#740D3F", "#4F0329"), "#740D3F", "#5A1032")),
            Triple("ROSE_A-V4-rose-cristal", "A", v("Rose Laetare — A-V4 dominante rose cristal, lancettes en dégradé (étape 21)",
                listOf("#F5D4DE", "#9D2453", "#740D3F", "#740D3F"), "#740D3F", "#740D3F")),
            Triple("ROSE_A-V5-grenat-spirale", "A", v("Rose Laetare — A-V5 = V1, lancettes en spirale de 24 teintes (étape 21)", grenat, "#5A1032", "#4F0329", 2)))
    }

    /** Rose Laetare pour A, étape 22 (4 déc. 2026), avis de Laetitia sur V1 :
     *  dégradé vertical de 12 teintes retenu pour les lancettes rayonnantes ;
     *  mais centre clair et couronne très foncée « fusionnés à la va-vite »,
     *  transition trop abrupte, aspect prune et vieillot. D'où : grandes
     *  lancettes d'une seule teinte (pied, milieu et tête), moins sombre que
     *  dans V1 ; transition par les grands écoinçons entre les lobes
     *  (spandrel1.outer), éclaircis ; bord grenat #740D3F (plus de #3D041F ni
     *  #4F0329) ; lunules grenat ; ombre adoucie (lightShadow 0,5), le bas ne
     *  tombe plus dans le noir. Lobes grenat (ils sertissent l'or des
     *  médaillons). Oculus, pétales et lancettes rayonnantes comme V1.
     *  U1 : couronne rubis #9D2453, écoinçons rose Laetare #EFA5BA.
     *  U2 : couronne framboise #C33E64, écoinçons rose cristal #F5D4DE.
     *  U3 : U1, écoinçons dans le dégradé des lancettes rayonnantes.
     *  U4 : U2, écoinçons dans le dégradé. */
    val ROSE_ABX_PISTES_22: List<Triple<String, String, RosacePalette>> by lazy {
        val v1 = ROSE_ABX_PISTES_21.first { it.first == "ROSE_A-V1-grenat" }.third
        fun u(nom: String, couronne: String, ecoincons: String?, ): RosacePalette {
            val m = mutableMapOf("lancet2.inner" to couronne, "lancet2.middle" to couronne, "lancet2.head" to couronne,
                "spandrel2" to "#740D3F", "arch_spandrel" to "#740D3F", "head_lune" to "#740D3F",
                "spandrel1.outer" to (ecoincons ?: degrade12[6]))
            if (ecoincons == null) degrade12.forEachIndexed { k, h -> m["spandrel1.outer#g" + k.toString().padStart(2, '0')] = h }
            return v1.copy(name = nom, lightShadow = 0.5, overrides = v1.overrides + m.mapValues { c(it.value) })
        }
        listOf(
            Triple("ROSE_A-U1-rubis-ecoincons-laetare", "A", u("Rose Laetare — A-U1 couronne rubis, écoinçons rose Laetare (étape 22)", "#9D2453", "#EFA5BA")),
            Triple("ROSE_A-U2-framboise-ecoincons-cristal", "A", u("Rose Laetare — A-U2 couronne framboise, écoinçons rose cristal (étape 22)", "#C33E64", "#F5D4DE")),
            Triple("ROSE_A-U3-rubis-ecoincons-degrade", "A", u("Rose Laetare — A-U3 couronne rubis, écoinçons en dégradé (étape 22)", "#9D2453", null)),
            Triple("ROSE_A-U4-framboise-ecoincons-degrade", "A", u("Rose Laetare — A-U4 couronne framboise, écoinçons en dégradé (étape 22)", "#C33E64", null)),
            ROSE_ABX_PISTES_21.first { it.first == "ROSE_A-V1-grenat" })
    }

    /** Rose Laetare pour A, étape 23 (4 déc. 2026), avis de Laetitia sur
     *  l'étape 22 : grandes lancettes en dégradé subtil (pied, milieu, tête),
     *  pas d'une seule teinte ; framboise des grandes lancettes de U2 et U4
     *  « sous-ton jaune » ; voile grisâtre sur les grenats de V1 et les rubis
     *  de U2, U3. Nouveaux sombres, plus froids et plus saturés à clarté
     *  égale, appliqués à toutes les pièces sombres (couronne, bord, lobes,
     *  lunules, anneau de l'oculus, petits écoinçons) :
     *  S1 bordeaux violacé (teinte 350°), S2 prune (335°), S3 cerise (10°) ;
     *  pied, milieu et tête des grandes lancettes à 0,46, 0,42 et 0,38 de
     *  clarté (S3 : 0,48, 0,44, 0,40), bord 0,32 (S3 : 0,34), autres sombres
     *  0,36 (S3 : 0,38). S4 et S5 : S1 et S2 avec la bordure (écoinçons du
     *  bord) en violet #501D7A (0,36 ; 305°), en écho au violet de l'Avent et
     *  du Carême. Base U3 : lancettes rayonnantes et écoinçons entre les lobes
     *  en dégradé vertical, ombre adoucie, lumière 20, or. */
    val ROSE_ABX_PISTES_23: List<Triple<String, String, RosacePalette>> by lazy {
        val u3 = ROSE_ABX_PISTES_22.first { it.first == "ROSE_A-U3-rubis-ecoincons-degrade" }.third
        fun s(nom: String, t: List<String>, bord: String = t[3]) = u3.copy(name = nom, overrides = u3.overrides + mapOf(
            "lancet2.inner" to t[0], "lancet2.middle" to t[1], "lancet2.head" to t[2], "spandrel2" to bord,
            "arch_spandrel" to t[4], "head_lune" to t[4], "oculus.oc_out" to t[4], "spandrel1.inner" to t[4]).mapValues { c(it.value) })
        val bordeaux = listOf("#942464", "#841C58", "#74144D", "#5B0C3B", "#6C1047"); val prune = listOf("#872E78", "#78276B", "#691F5D", "#521648", "#611D55"); val cerise = listOf("#AA1546", "#990B3D", "#860734", "#6A0628", "#7C0930")
        listOf(
            Triple("ROSE_A-S1-bordeaux-violace", "A", s("Rose Laetare — A-S1 bordeaux violacé (étape 23)", bordeaux)),
            Triple("ROSE_A-S2-prune", "A", s("Rose Laetare — A-S2 prune (étape 23)", prune)),
            Triple("ROSE_A-S3-cerise", "A", s("Rose Laetare — A-S3 cerise (étape 23)", cerise)),
            Triple("ROSE_A-S4-bordeaux-bord-violet", "A", s("Rose Laetare — A-S4 bordeaux violacé, bordure violette (étape 23)", bordeaux, "#501D7A")),
            Triple("ROSE_A-S5-prune-bord-violet", "A", s("Rose Laetare — A-S5 prune, bordure violette (étape 23)", prune, "#501D7A")))
    }

    /** Rose Laetare pour A, étape 24 (4 déc. 2026), avis de Laetitia sur
     *  l'étape 23 : cerise trop rouge ; bordeaux et violet ne vont pas
     *  ensemble ; prune et violet en rupture (le violet est bien plus froid).
     *  Demandes : (1) des grenats sans voile grisâtre pour la couronne et la
     *  bordure ; (2) en variante, exactement la bordure des B1 et B2
     *  violettes (VIOLET_B1/B2, deepBig #190045).
     *  Grenats à la saturation maximale permise à leur clarté, teinte 356°
     *  (celle du grenat de la C2, #740D3F, qui est déjà à ce maximum) :
     *  #5F0535 (0,32), #70083F (0,36), #810C4A (0,40), #950956 (0,44),
     *  #A70D61 (0,48). R1 profond : grandes lancettes #950956 → #810C4A →
     *  #70083F, bord #5F0535 ; R3 lumineux : un cran plus clair (#A70D61 →
     *  #950956 → #810C4A, bord #70083F) ; autres sombres #70083F. R2, R4 :
     *  R1, R3 avec la bordure violette #190045. Base S1 (étape 23). */
    val ROSE_ABX_PISTES_24: List<Triple<String, String, RosacePalette>> by lazy {
        val s1 = ROSE_ABX_PISTES_23.first { it.first == "ROSE_A-S1-bordeaux-violace" }.third
        fun r(nom: String, t: List<String>, bord: String) = s1.copy(name = nom, overrides = s1.overrides + mapOf(
            "lancet2.inner" to t[0], "lancet2.middle" to t[1], "lancet2.head" to t[2], "spandrel2" to bord,
            "arch_spandrel" to "#70083F", "head_lune" to "#70083F", "oculus.oc_out" to "#70083F", "spandrel1.inner" to "#70083F").mapValues { c(it.value) })
        val profond = listOf("#950956", "#810C4A", "#70083F"); val lumineux = listOf("#A70D61", "#950956", "#810C4A")
        listOf(
            Triple("ROSE_A-R1-grenat-profond", "A", r("Rose Laetare — A-R1 grenat vif profond (étape 24)", profond, "#5F0535")),
            Triple("ROSE_A-R2-grenat-profond-bord-violet", "A", r("Rose Laetare — A-R2 grenat vif profond, bordure violette des B (étape 24)", profond, "#190045")),
            Triple("ROSE_A-R3-grenat-lumineux", "A", r("Rose Laetare — A-R3 grenat vif lumineux (étape 24)", lumineux, "#70083F")),
            Triple("ROSE_A-R4-grenat-lumineux-bord-violet", "A", r("Rose Laetare — A-R4 grenat vif lumineux, bordure violette des B (étape 24)", lumineux, "#190045")))
    }

    /** Rose Laetare pour A, étape 25 (4 déc. 2026), avis de Laetitia sur
     *  l'étape 24 : bordure violette des B (R2, R4) écartée ; grenat à
     *  éclaircir encore ; bordures rose cristal et rose Laetare à essayer.
     *  Q1 : un cran plus clair que R3, toujours à saturation maximale à la
     *  teinte 356° : grandes lancettes #B9186D (0,52) → #A70D61 (0,48) →
     *  #950956 (0,44), bordure, lobes, lunules et anneau #810C4A (0,40).
     *  Q2, Q3 : R3 avec la bordure (écoinçons du bord) en rose cristal
     *  #F5D4DE ou en rose Laetare #EFA5BA. Q4 : Q1 avec la bordure rose
     *  Laetare. */
    val ROSE_ABX_PISTES_25: List<Triple<String, String, RosacePalette>> by lazy {
        val r3 = ROSE_ABX_PISTES_24.first { it.first == "ROSE_A-R3-grenat-lumineux" }.third
        val q1 = r3.copy(name = "Rose Laetare — A-Q1 grenat plus clair (étape 25)", overrides = r3.overrides + mapOf(
            "lancet2.inner" to "#B9186D", "lancet2.middle" to "#A70D61", "lancet2.head" to "#950956", "spandrel2" to "#810C4A",
            "arch_spandrel" to "#810C4A", "head_lune" to "#810C4A", "oculus.oc_out" to "#810C4A", "spandrel1.inner" to "#810C4A").mapValues { c(it.value) })
        fun bord(p: RosacePalette, nom: String, h: String) = p.copy(name = nom, overrides = p.overrides + ("spandrel2" to c(h)))
        listOf(
            Triple("ROSE_A-Q1-grenat-plus-clair", "A", q1),
            Triple("ROSE_A-Q2-R3-bord-rose-cristal", "A", bord(r3, "Rose Laetare — A-Q2 grenat lumineux, bordure rose cristal (étape 25)", "#F5D4DE")),
            Triple("ROSE_A-Q3-R3-bord-rose-laetare", "A", bord(r3, "Rose Laetare — A-Q3 grenat lumineux, bordure rose Laetare (étape 25)", "#EFA5BA")),
            Triple("ROSE_A-Q4-Q1-bord-rose-laetare", "A", bord(q1, "Rose Laetare — A-Q4 grenat plus clair, bordure rose Laetare (étape 25)", "#EFA5BA")),
            ROSE_ABX_PISTES_24.first { it.first == "ROSE_A-R3-grenat-lumineux" })
    }

    /** Étape 26 (4 déc. 2026) : la pierre des remplages. Dans un vrai vitrail à
     *  contre-jour, le remplage se lit en ombre ; notre pierre #D9DAD6 (gris
     *  clair, L 0,89) dessine au contraire un réseau clair sur des verres
     *  sombres (effet « dentelle »). Trois pierres, en teinte 356° (celle du
     *  rose) à faible chroma, sur R3 (bordure grenat) et sur Q3 (bordure rose
     *  Laetare) ; R3 et Q3 d'origine servent de référence.
     *  - P1 claire chaude #D5C6CB (L 0,84) : rosé, changement discret ;
     *  - P2 moyenne #8B7B80 (L 0,60) : moins de contraste avec la couronne ;
     *  - P3 sombre #2D2327 (L 0,27) : silhouette, comme à contre-jour.
     *  Seule la pierre change ; plombs, verres, lumière et or sont inchangés. */
    val ROSE_ABX_PISTES_26: List<Triple<String, String, RosacePalette>> by lazy {
        val r3 = ROSE_ABX_PISTES_25.first { it.first == "ROSE_A-R3-grenat-lumineux" }
        val q3 = ROSE_ABX_PISTES_25.first { it.first == "ROSE_A-Q3-R3-bord-rose-laetare" }
        val pierres = listOf(Triple("P1", "pierre-claire-chaude", "#D5C6CB"), Triple("P2", "pierre-moyenne", "#8B7B80"), Triple("P3", "pierre-sombre", "#2D2327"))
        fun variantes(base: Triple<String, String, RosacePalette>, code: String, libelle: String) = listOf(base) + pierres.map { (p, slug, h) ->
            Triple("ROSE_A-$code$p-$slug", "A", base.third.copy(name = "Rose Laetare — A-$code$p $libelle, pierre $h (étape 26)", stone = c(h))) }
        variantes(r3, "R3", "grenat lumineux") + variantes(q3, "Q3", "bordure rose Laetare")
    }

    /** Étape 27 (4 déc. 2026), brief de l'autre IA : une rosace « vraiment
     *  rose », pas grenat et ivoire avec du rose. Cœur, petites lancettes,
     *  plombs, or, lobes, lunules et écoinçons entre les lobes : ceux de R3
     *  (étape 24), inchangés ; seules les grandes lancettes et la bordure
     *  changent, pour mesurer l'effet de ces deux zones seules. Pierre
     *  #D9DAD6, lumière 20, ombre adoucie, comme R3.
     *  Roses : teinte 0° (entre le grenat, 356°, et le framboise, 7°) ;
     *  saturation de chaque clarté = celle du dégradé des petites lancettes à
     *  la même clarté, + 15 % (même famille, un peu plus soutenue) ; à 0,80
     *  on retrouve le rose Laetare #EFA5BA. Grenats saturés de l'étape 24.
     *  Têtes des grandes lancettes : clarté 0,70 au plus (l'or des trèfles
     *  ne touche jamais un rose clair).
     *  Qualificatifs (crownQualifiers) : « #gNN » dégradé vertical en 12 crans
     *  (00 en haut), « #axe » les 8 lancettes de part et d'autre des axes,
     *  « #odd » une lancette (ou une pièce de bordure) sur deux.
     *  A1 rose Laetare lumineux, bordure grenat nuancée (#810C4A / #70083F
     *  en alternance) ; A2 dégradé de roses dans chaque lancette (pied clair,
     *  tête framboise), bordure de A1 ; A3 alternance de deux roses lancette
     *  par lancette, bordure rose Laetare soutenu ; A4 rose majoritaire,
     *  croix de grenat (8 lancettes sur les axes, prolongeant la croix des
     *  pétales), bordure de A3 ; A5 rose plus profond, bordure en dégradé
     *  vertical du rose clair (haut) au framboise (bas) ; A6 « aube » :
     *  dégradé vertical de toute la couronne, roses en haut, grenats en bas,
     *  bordure de même. R3 et Q3 : références. */
    val ROSE_ABX_PISTES_27: List<Triple<String, String, RosacePalette>> by lazy {
        val r3 = ROSE_ABX_PISTES_25.first { it.first == "ROSE_A-R3-grenat-lumineux" }
        val q3 = ROSE_ABX_PISTES_25.first { it.first == "ROSE_A-Q3-R3-bord-rose-laetare" }
        fun v(code: String, nom: String, m: Map<String, String>) = Triple(code, "A",
            r3.third.copy(name = nom, crownQualifiers = true, overrides = r3.third.overrides + m.mapValues { c(it.value) }))
        listOf(r3, q3,
            v("ROSE_A-A1-rose-laetare-lumineux", "Rose Laetare — A-A1 grandes lancettes rose Laetare lumineux, bordure grenat nuancée (étape 27)", mapOf(
                "lancet2.inner" to "#DD6F95",
                "lancet2.middle" to "#D65C88",
                "lancet2.head" to "#CF477C",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
            v("ROSE_A-A2-degrade-de-roses", "Rose Laetare — A-A2 dégradé de roses dans chaque grande lancette, bordure grenat nuancée (étape 27)", mapOf(
                "lancet2.inner" to "#E68BA8",
                "lancet2.middle" to "#D8618B",
                "lancet2.head" to "#C23870",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
            v("ROSE_A-A3-alternance-deux-roses", "Rose Laetare — A-A3 alternance de deux roses, bordure rose Laetare (étape 27)", mapOf(
                "lancet2.inner" to "#E0799B",
                "lancet2.middle" to "#DC6A91",
                "lancet2.head" to "#D65C88",
                "lancet2.inner#odd" to "#C93F76",
                "lancet2.middle#odd" to "#BE346D",
                "lancet2.head#odd" to "#B42965",
                "spandrel2" to "#E382A1")),
            v("ROSE_A-A4-croix-grenat", "Rose Laetare — A-A4 rose majoritaire et croix grenat, bordure rose Laetare (étape 27)", mapOf(
                "lancet2.inner" to "#DA668E",
                "lancet2.middle" to "#D55785",
                "lancet2.head" to "#CF477C",
                "lancet2.inner#axe" to "#A70D61",
                "lancet2.middle#axe" to "#950956",
                "lancet2.head#axe" to "#810C4A",
                "spandrel2" to "#E382A1")),
            v("ROSE_A-A5-rose-bordure-degradee", "Rose Laetare — A-A5 rose uni, bordure en dégradé rose-framboise (étape 27)", mapOf(
                "lancet2.inner" to "#D35182",
                "lancet2.middle" to "#CC4279",
                "lancet2.head" to "#C23870",
                "spandrel2#g00" to "#E68BA8",
                "spandrel2#g01" to "#E383A1",
                "spandrel2#g02" to "#DF7C9B",
                "spandrel2#g03" to "#DC7495",
                "spandrel2#g04" to "#D86D8E",
                "spandrel2#g05" to "#D46588",
                "spandrel2#g06" to "#D15D82",
                "spandrel2#g07" to "#CD557B",
                "spandrel2#g08" to "#C94C75",
                "spandrel2#g09" to "#C5436F",
                "spandrel2#g10" to "#C13A69",
                "spandrel2#g11" to "#BD3063")),
            v("ROSE_A-A6-aube", "Rose Laetare — A-A6 aube : dégradé vertical des roses aux grenats (étape 27)", mapOf(
                "lancet2.inner#g00" to "#E382A1",
                "lancet2.inner#g01" to "#DE799B",
                "lancet2.inner#g02" to "#D97095",
                "lancet2.inner#g03" to "#D3688F",
                "lancet2.inner#g04" to "#CE5F89",
                "lancet2.inner#g05" to "#C95583",
                "lancet2.inner#g06" to "#C34C7D",
                "lancet2.inner#g07" to "#BE4278",
                "lancet2.inner#g08" to "#B83872",
                "lancet2.inner#g09" to "#B22D6C",
                "lancet2.inner#g10" to "#AD2067",
                "lancet2.inner#g11" to "#A70D61",
                "lancet2.middle#g00" to "#DF7498",
                "lancet2.middle#g01" to "#D86C92",
                "lancet2.middle#g02" to "#D2648C",
                "lancet2.middle#g03" to "#CB5B85",
                "lancet2.middle#g04" to "#C4537F",
                "lancet2.middle#g05" to "#BE4B79",
                "lancet2.middle#g06" to "#B74273",
                "lancet2.middle#g07" to "#B0396D",
                "lancet2.middle#g08" to "#A93067",
                "lancet2.middle#g09" to "#A32562",
                "lancet2.middle#g10" to "#9C1A5C",
                "lancet2.middle#g11" to "#950956",
                "lancet2.head#g00" to "#DA668E",
                "lancet2.head#g01" to "#D25F88",
                "lancet2.head#g02" to "#C95781",
                "lancet2.head#g03" to "#C1507B",
                "lancet2.head#g04" to "#B94874",
                "lancet2.head#g05" to "#B1416E",
                "lancet2.head#g06" to "#A93968",
                "lancet2.head#g07" to "#A13162",
                "lancet2.head#g08" to "#99295C",
                "lancet2.head#g09" to "#912156",
                "lancet2.head#g10" to "#891750",
                "lancet2.head#g11" to "#810C4A",
                "spandrel2#g00" to "#D65C88",
                "spandrel2#g01" to "#CB5480",
                "spandrel2#g02" to "#BF4D78",
                "spandrel2#g03" to "#B44570",
                "spandrel2#g04" to "#A93D68",
                "spandrel2#g05" to "#9E3661",
                "spandrel2#g06" to "#932E59",
                "spandrel2#g07" to "#892752",
                "spandrel2#g08" to "#7E1F4A",
                "spandrel2#g09" to "#741743",
                "spandrel2#g10" to "#690F3C",
                "spandrel2#g11" to "#5F0535")),
        )
    }

    /** Étape 28 (4 déc. 2026), trois pistes de Claude après l'étape 27 (la
     *  couronne rose y perdait la lumière du cœur, le haut tournait au rose
     *  bonbon, l'or perdait son écrin). Principes : couronne nettement plus
     *  sombre que le cœur, le rose venant de la teinte et non de la clarté
     *  (roses profonds 0,50 à 0,62) ; bordure sombre ; lumière directionnelle
     *  réduite à 12 sur la couronne seule (crownLight ; cœur inchangé à 20) ;
     *  têtes des grandes lancettes plus sombres que leur pied (écrin de l'or).
     *  Zones intermédiaires, cœur, or, pierre et plombs : ceux de R3.
     *  P1 « aube resserrée » : A6 avec un dégradé vertical plus court, de
     *  #D35182 / #CF477C / #C93F76 (pied / milieu / tête, en haut) aux
     *  grenats #A70D61 / #950956 / #810C4A (en bas) ; bordure de #AD215F
     *  (haut) à #5F0535 (bas).
     *  P2 hybride A1-R3 : grandes lancettes rose profond #C93F76 / #BB316A /
     *  #AD215F ; bordure grenat #810C4A et #70083F en alternance.
     *  P3 : P2 avec une croix adoucie, les 8 lancettes des axes en framboise
     *  profond #A31257 / #950E4F / #880947 (teinte 0°), pour faire écho à la
     *  croix des pétales sans l'écraser. Références : R3 et A6. */
    val ROSE_ABX_PISTES_28: List<Triple<String, String, RosacePalette>> by lazy {
        val r3 = ROSE_ABX_PISTES_25.first { it.first == "ROSE_A-R3-grenat-lumineux" }
        val a6 = ROSE_ABX_PISTES_27.first { it.first == "ROSE_A-A6-aube" }
        fun v(code: String, nom: String, m: Map<String, String>) = Triple(code, "A",
            r3.third.copy(name = nom, crownQualifiers = true, crownLight = 12.0, overrides = r3.third.overrides + m.mapValues { c(it.value) }))
        listOf(r3, a6,
            v("ROSE_A-P1-aube-resserree", "Rose Laetare — A-P1 aube resserrée, lumière de la couronne 12 (étape 28)", mapOf(
                "lancet2.inner#g00" to "#D35182",
                "lancet2.inner#g01" to "#CF4C7F",
                "lancet2.inner#g02" to "#CB477C",
                "lancet2.inner#g03" to "#C74279",
                "lancet2.inner#g04" to "#C33D76",
                "lancet2.inner#g05" to "#BF3773",
                "lancet2.inner#g06" to "#BB3270",
                "lancet2.inner#g07" to "#B72C6D",
                "lancet2.inner#g08" to "#B3266A",
                "lancet2.inner#g09" to "#AF1F67",
                "lancet2.inner#g10" to "#AB1764",
                "lancet2.inner#g11" to "#A70D61",
                "lancet2.middle#g00" to "#CF477C",
                "lancet2.middle#g01" to "#CA4278",
                "lancet2.middle#g02" to "#C43E75",
                "lancet2.middle#g03" to "#BF3971",
                "lancet2.middle#g04" to "#BA346E",
                "lancet2.middle#g05" to "#B42F6A",
                "lancet2.middle#g06" to "#AF2A67",
                "lancet2.middle#g07" to "#AA2564",
                "lancet2.middle#g08" to "#A51F60",
                "lancet2.middle#g09" to "#9F195D",
                "lancet2.middle#g10" to "#9A1259",
                "lancet2.middle#g11" to "#950956",
                "lancet2.head#g00" to "#C93F76",
                "lancet2.head#g01" to "#C23B72",
                "lancet2.head#g02" to "#BC366E",
                "lancet2.head#g03" to "#B5326A",
                "lancet2.head#g04" to "#AE2E66",
                "lancet2.head#g05" to "#A82962",
                "lancet2.head#g06" to "#A1255E",
                "lancet2.head#g07" to "#9B215A",
                "lancet2.head#g08" to "#941C56",
                "lancet2.head#g09" to "#8E1752",
                "lancet2.head#g10" to "#87124E",
                "lancet2.head#g11" to "#810C4A",
                "spandrel2#g00" to "#AD215F",
                "spandrel2#g01" to "#A61E5B",
                "spandrel2#g02" to "#9E1C57",
                "spandrel2#g03" to "#971953",
                "spandrel2#g04" to "#90174F",
                "spandrel2#g05" to "#89144B",
                "spandrel2#g06" to "#811148",
                "spandrel2#g07" to "#7A0F44",
                "spandrel2#g08" to "#730C40",
                "spandrel2#g09" to "#6D0A3C",
                "spandrel2#g10" to "#660739",
                "spandrel2#g11" to "#5F0535")),
            v("ROSE_A-P2-rose-profond-bord-grenat", "Rose Laetare — A-P2 rose profond, bordure grenat, lumière de la couronne 12 (étape 28)", mapOf(
                "lancet2.inner" to "#C93F76",
                "lancet2.middle" to "#BB316A",
                "lancet2.head" to "#AD215F",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
            v("ROSE_A-P3-croix-framboise", "Rose Laetare — A-P3 P2 avec croix framboise profond, lumière de la couronne 12 (étape 28)", mapOf(
                "lancet2.inner" to "#C93F76",
                "lancet2.middle" to "#BB316A",
                "lancet2.head" to "#AD215F",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F",
                "lancet2.inner#axe" to "#A31257",
                "lancet2.middle#axe" to "#950E4F",
                "lancet2.head#axe" to "#880947")),
        )
    }

    /** Étape 29 (4 déc. 2026), avis de Laetitia sur l'étape 28 : P3
     *  (alternance de la croix) écartée ; P1 à resserrer encore ; idée de
     *  Laetitia : les grandes lancettes reprennent le dégradé vertical des
     *  petites lancettes, inversé (au-dessus d'une petite lancette rose
     *  cristal, une grande lancette framboise, et inversement), chaque grande
     *  lancette en trois teintes proches qui foncent du pied à la tête (un
     *  cran du dégradé à chaque fois ; au-delà du framboise, le dégradé est
     *  prolongé de deux crans, #BD2B5A et #B61050). Base commune : R3,
     *  crownQualifiers, lumière de la couronne 12 (crownLight).
     *  P1b : P1 resserrée, de #C93F76 / #BE346D / #B42965 (haut) à #AE1967 /
     *  #A20E5E / #950956 (bas) ; bordure de #8A104D à #5F0535.
     *  G1 : dégradé inversé exact (en haut #C33E64 / #BD2B5A / #B61050, en
     *  bas #F5D4DE / #F2C7D4 / #EEBAC9) ; bordure grenat de P2.
     *  G2 : mêmes clartés que G1, roses de teinte 0° (ceux des étapes 27 et
     *  28), pour éviter le sous-ton jaune du framboise en grande surface.
     *  G3 : G1 dont le côté clair est resserré (le pied le plus pâle est
     *  #E6A0B3), moins délavé en bas. Références : P1 et P2 (étape 28). */
    val ROSE_ABX_PISTES_29: List<Triple<String, String, RosacePalette>> by lazy {
        val r3 = ROSE_ABX_PISTES_25.first { it.first == "ROSE_A-R3-grenat-lumineux" }
        val e28 = ROSE_ABX_PISTES_28.associateBy { it.first }
        fun v(code: String, nom: String, m: Map<String, String>) = Triple(code, "A",
            r3.third.copy(name = nom, crownQualifiers = true, crownLight = 12.0, overrides = r3.third.overrides + m.mapValues { c(it.value) }))
        listOf(e28.getValue("ROSE_A-P1-aube-resserree"), e28.getValue("ROSE_A-P2-rose-profond-bord-grenat"),
            v("ROSE_A-P1b-aube-resserree-2", "Rose Laetare — A-P1b aube resserrée une seconde fois (étape 29)", mapOf(
                "lancet2.inner#g00" to "#C93F76",
                "lancet2.inner#g01" to "#C73C75",
                "lancet2.inner#g02" to "#C43973",
                "lancet2.inner#g03" to "#C23672",
                "lancet2.inner#g04" to "#BF3371",
                "lancet2.inner#g05" to "#BD306F",
                "lancet2.inner#g06" to "#BA2C6E",
                "lancet2.inner#g07" to "#B8296C",
                "lancet2.inner#g08" to "#B5256B",
                "lancet2.inner#g09" to "#B3216A",
                "lancet2.inner#g10" to "#B01D68",
                "lancet2.inner#g11" to "#AE1967",
                "lancet2.middle#g00" to "#BE346D",
                "lancet2.middle#g01" to "#BB316C",
                "lancet2.middle#g02" to "#B92E6A",
                "lancet2.middle#g03" to "#B62B69",
                "lancet2.middle#g04" to "#B42868",
                "lancet2.middle#g05" to "#B12566",
                "lancet2.middle#g06" to "#AF2265",
                "lancet2.middle#g07" to "#AC1F63",
                "lancet2.middle#g08" to "#AA1B62",
                "lancet2.middle#g09" to "#A71761",
                "lancet2.middle#g10" to "#A5135F",
                "lancet2.middle#g11" to "#A20E5E",
                "lancet2.head#g00" to "#B42965",
                "lancet2.head#g01" to "#B12764",
                "lancet2.head#g02" to "#AE2462",
                "lancet2.head#g03" to "#AB2261",
                "lancet2.head#g04" to "#A91F60",
                "lancet2.head#g05" to "#A61D5E",
                "lancet2.head#g06" to "#A31A5D",
                "lancet2.head#g07" to "#A0175B",
                "lancet2.head#g08" to "#9D145A",
                "lancet2.head#g09" to "#9B1159",
                "lancet2.head#g10" to "#980D57",
                "lancet2.head#g11" to "#950956",
                "spandrel2#g00" to "#8A104D",
                "spandrel2#g01" to "#860F4B",
                "spandrel2#g02" to "#820E49",
                "spandrel2#g03" to "#7E0D46",
                "spandrel2#g04" to "#7A0C44",
                "spandrel2#g05" to "#760B42",
                "spandrel2#g06" to "#720940",
                "spandrel2#g07" to "#6E083E",
                "spandrel2#g08" to "#6A073B",
                "spandrel2#g09" to "#670739",
                "spandrel2#g10" to "#630637",
                "spandrel2#g11" to "#5F0535")),
            v("ROSE_A-G1-degrade-inverse", "Rose Laetare — A-G1 grandes lancettes en dégradé inversé de celui des petites lancettes (étape 29)", mapOf(
                "lancet2.inner#g00" to "#C33E64",
                "lancet2.middle#g00" to "#BD2B5A",
                "lancet2.head#g00" to "#B61050",
                "lancet2.inner#g01" to "#C94E70",
                "lancet2.middle#g01" to "#C33E64",
                "lancet2.head#g01" to "#BD2B5A",
                "lancet2.inner#g02" to "#CE5D7B",
                "lancet2.middle#g02" to "#C94E70",
                "lancet2.head#g02" to "#C33E64",
                "lancet2.inner#g03" to "#D36B86",
                "lancet2.middle#g03" to "#CE5D7B",
                "lancet2.head#g03" to "#C94E70",
                "lancet2.inner#g04" to "#D87892",
                "lancet2.middle#g04" to "#D36B86",
                "lancet2.head#g04" to "#CE5D7B",
                "lancet2.inner#g05" to "#DD859D",
                "lancet2.middle#g05" to "#D87892",
                "lancet2.head#g05" to "#D36B86",
                "lancet2.inner#g06" to "#E293A8",
                "lancet2.middle#g06" to "#DD859D",
                "lancet2.head#g06" to "#D87892",
                "lancet2.inner#g07" to "#E6A0B3",
                "lancet2.middle#g07" to "#E293A8",
                "lancet2.head#g07" to "#DD859D",
                "lancet2.inner#g08" to "#EAADBE",
                "lancet2.middle#g08" to "#E6A0B3",
                "lancet2.head#g08" to "#E293A8",
                "lancet2.inner#g09" to "#EEBAC9",
                "lancet2.middle#g09" to "#EAADBE",
                "lancet2.head#g09" to "#E6A0B3",
                "lancet2.inner#g10" to "#F2C7D4",
                "lancet2.middle#g10" to "#EEBAC9",
                "lancet2.head#g10" to "#EAADBE",
                "lancet2.inner#g11" to "#F5D4DE",
                "lancet2.middle#g11" to "#F2C7D4",
                "lancet2.head#g11" to "#EEBAC9",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
            v("ROSE_A-G2-degrade-inverse-rose-froid", "Rose Laetare — A-G2 dégradé inversé, roses à 0° (sans sous-ton jaune) (étape 29)", mapOf(
                "lancet2.inner#g00" to "#C43971",
                "lancet2.middle#g00" to "#B92E69",
                "lancet2.head#g00" to "#AE2260",
                "lancet2.inner#g01" to "#CE447A",
                "lancet2.middle#g01" to "#C43971",
                "lancet2.head#g01" to "#B92E69",
                "lancet2.inner#g02" to "#D45484",
                "lancet2.middle#g02" to "#CE447A",
                "lancet2.head#g02" to "#C43971",
                "lancet2.inner#g03" to "#D9648D",
                "lancet2.middle#g03" to "#D45484",
                "lancet2.head#g03" to "#CE447A",
                "lancet2.inner#g04" to "#DE7296",
                "lancet2.middle#g04" to "#D9648D",
                "lancet2.head#g04" to "#D45484",
                "lancet2.inner#g05" to "#E380A0",
                "lancet2.middle#g05" to "#DE7296",
                "lancet2.head#g05" to "#D9648D",
                "lancet2.inner#g06" to "#E78FAA",
                "lancet2.middle#g06" to "#E380A0",
                "lancet2.head#g06" to "#DE7296",
                "lancet2.inner#g07" to "#EC9CB4",
                "lancet2.middle#g07" to "#E78FAA",
                "lancet2.head#g07" to "#E380A0",
                "lancet2.inner#g08" to "#EFAABE",
                "lancet2.middle#g08" to "#EC9CB4",
                "lancet2.head#g08" to "#E78FAA",
                "lancet2.inner#g09" to "#F3B8C8",
                "lancet2.middle#g09" to "#EFAABE",
                "lancet2.head#g09" to "#EC9CB4",
                "lancet2.inner#g10" to "#F6C5D3",
                "lancet2.middle#g10" to "#F3B8C8",
                "lancet2.head#g10" to "#EFAABE",
                "lancet2.inner#g11" to "#F5D4DE",
                "lancet2.middle#g11" to "#F6C5D3",
                "lancet2.head#g11" to "#F3B8C8",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
            v("ROSE_A-G3-degrade-inverse-resserre", "Rose Laetare — A-G3 dégradé inversé, côté clair resserré (étape 29)", mapOf(
                "lancet2.inner#g00" to "#C33E64",
                "lancet2.middle#g00" to "#BD2B5A",
                "lancet2.head#g00" to "#B61050",
                "lancet2.inner#g01" to "#C7486B",
                "lancet2.middle#g01" to "#C33E64",
                "lancet2.head#g01" to "#BD2B5A",
                "lancet2.inner#g02" to "#CA5271",
                "lancet2.middle#g02" to "#C54367",
                "lancet2.head#g02" to "#BD2B5A",
                "lancet2.inner#g03" to "#CE5B78",
                "lancet2.middle#g03" to "#C84D6D",
                "lancet2.head#g03" to "#C33E64",
                "lancet2.inner#g04" to "#D2647F",
                "lancet2.middle#g04" to "#CC5674",
                "lancet2.head#g04" to "#C6476A",
                "lancet2.inner#g05" to "#D56D86",
                "lancet2.middle#g05" to "#D05F7B",
                "lancet2.head#g05" to "#CA5170",
                "lancet2.inner#g06" to "#D8768C",
                "lancet2.middle#g06" to "#D36882",
                "lancet2.head#g06" to "#CE5A77",
                "lancet2.inner#g07" to "#DB7E93",
                "lancet2.middle#g07" to "#D67189",
                "lancet2.head#g07" to "#D1637E",
                "lancet2.inner#g08" to "#DE879A",
                "lancet2.middle#g08" to "#DA798F",
                "lancet2.head#g08" to "#D46C85",
                "lancet2.inner#g09" to "#E18FA2",
                "lancet2.middle#g09" to "#DD8296",
                "lancet2.head#g09" to "#D8758B",
                "lancet2.inner#g10" to "#E497A9",
                "lancet2.middle#g10" to "#E08A9D",
                "lancet2.head#g10" to "#DB7D92",
                "lancet2.inner#g11" to "#E7A0B0",
                "lancet2.middle#g11" to "#E293A5",
                "lancet2.head#g11" to "#DE8699",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
        )
    }

    /** Étape 30 (4 déc. 2026), idée de Laetitia : les grandes lancettes
     *  reprennent le dégradé vertical des petites lancettes, dans le même sens
     *  (au-dessus d'une petite lancette rose cristal, une grande lancette rose
     *  cristal ; au-dessus du framboise, du framboise), chaque grande lancette
     *  en trois teintes proches qui foncent du pied à la tête (un cran du
     *  dégradé à chaque fois). Échelle : les 12 crans des petites lancettes,
     *  prolongés de 6 crans du framboise #C33E64 vers le grenat #950956.
     *  Bordure grenat de P2 (#810C4A / #70083F), lumière de la couronne 12.
     *  H1 : exactement l'échelle des petites lancettes (haut #F5D4DE /
     *  #F2C7D4 / #EEBAC9, bas #C33E64 / #BB3762 / #B33060).
     *  H2 : côté clair resserré (haut #E6A0B3 / #E293A8 / #DD859D, bas comme
     *  H1).
     *  H3 : décalée vers le sombre, pour que la couronne reste plus sombre que
     *  le cœur (haut #DD859D / #D87892 / #D36B86, bas #A4205B / #9D1658 /
     *  #950956). Références : P1b (étape 29) et P2 (étape 28). G1 à G3
     *  (dégradé inversé) écartés. */
    val ROSE_ABX_PISTES_30: List<Triple<String, String, RosacePalette>> by lazy {
        val r3 = ROSE_ABX_PISTES_25.first { it.first == "ROSE_A-R3-grenat-lumineux" }
        fun v(code: String, nom: String, m: Map<String, String>) = Triple(code, "A",
            r3.third.copy(name = nom, crownQualifiers = true, crownLight = 12.0, overrides = r3.third.overrides + m.mapValues { c(it.value) }))
        listOf(ROSE_ABX_PISTES_29.first { it.first == "ROSE_A-P1b-aube-resserree-2" },
            ROSE_ABX_PISTES_28.first { it.first == "ROSE_A-P2-rose-profond-bord-grenat" },
            v("ROSE_A-H1-degrade-direct", "Rose Laetare — A-H1 grandes lancettes dans le dégradé des petites lancettes, du rose cristal au framboise (étape 30)", mapOf(
                "lancet2.inner#g00" to "#F5D4DE",
                "lancet2.middle#g00" to "#F2C7D4",
                "lancet2.head#g00" to "#EEBAC9",
                "lancet2.inner#g01" to "#F2C7D4",
                "lancet2.middle#g01" to "#EEBAC9",
                "lancet2.head#g01" to "#EAADBE",
                "lancet2.inner#g02" to "#EEBAC9",
                "lancet2.middle#g02" to "#EAADBE",
                "lancet2.head#g02" to "#E6A0B3",
                "lancet2.inner#g03" to "#EAADBE",
                "lancet2.middle#g03" to "#E6A0B3",
                "lancet2.head#g03" to "#E293A8",
                "lancet2.inner#g04" to "#E6A0B3",
                "lancet2.middle#g04" to "#E293A8",
                "lancet2.head#g04" to "#DD859D",
                "lancet2.inner#g05" to "#E293A8",
                "lancet2.middle#g05" to "#DD859D",
                "lancet2.head#g05" to "#D87892",
                "lancet2.inner#g06" to "#DD859D",
                "lancet2.middle#g06" to "#D87892",
                "lancet2.head#g06" to "#D36B86",
                "lancet2.inner#g07" to "#D87892",
                "lancet2.middle#g07" to "#D36B86",
                "lancet2.head#g07" to "#CE5D7B",
                "lancet2.inner#g08" to "#D36B86",
                "lancet2.middle#g08" to "#CE5D7B",
                "lancet2.head#g08" to "#C94E70",
                "lancet2.inner#g09" to "#CE5D7B",
                "lancet2.middle#g09" to "#C94E70",
                "lancet2.head#g09" to "#C33E64",
                "lancet2.inner#g10" to "#C94E70",
                "lancet2.middle#g10" to "#C33E64",
                "lancet2.head#g10" to "#BB3762",
                "lancet2.inner#g11" to "#C33E64",
                "lancet2.middle#g11" to "#BB3762",
                "lancet2.head#g11" to "#B33060",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
            v("ROSE_A-H2-degrade-direct-resserre", "Rose Laetare — A-H2 dégradé direct, côté clair resserré (#E6A0B3 en haut) (étape 30)", mapOf(
                "lancet2.inner#g00" to "#E6A0B3",
                "lancet2.middle#g00" to "#E293A8",
                "lancet2.head#g00" to "#DD859D",
                "lancet2.inner#g01" to "#E398AC",
                "lancet2.middle#g01" to "#DF8AA1",
                "lancet2.head#g01" to "#DA7D96",
                "lancet2.inner#g02" to "#E18FA5",
                "lancet2.middle#g02" to "#DC819A",
                "lancet2.head#g02" to "#D7748F",
                "lancet2.inner#g03" to "#DD869E",
                "lancet2.middle#g03" to "#D87993",
                "lancet2.head#g03" to "#D36C87",
                "lancet2.inner#g04" to "#DA7E97",
                "lancet2.middle#g04" to "#D5718B",
                "lancet2.head#g04" to "#D06380",
                "lancet2.inner#g05" to "#D77690",
                "lancet2.middle#g05" to "#D26884",
                "lancet2.head#g05" to "#CD5A79",
                "lancet2.inner#g06" to "#D46D88",
                "lancet2.middle#g06" to "#CF607D",
                "lancet2.head#g06" to "#CA5172",
                "lancet2.inner#g07" to "#D16581",
                "lancet2.middle#g07" to "#CC5676",
                "lancet2.head#g07" to "#C6476B",
                "lancet2.inner#g08" to "#CE5C7A",
                "lancet2.middle#g08" to "#C84D6F",
                "lancet2.head#g08" to "#C23D64",
                "lancet2.inner#g09" to "#CA5273",
                "lancet2.middle#g09" to "#C54367",
                "lancet2.head#g09" to "#BD3963",
                "lancet2.inner#g10" to "#C7486C",
                "lancet2.middle#g10" to "#C03B63",
                "lancet2.head#g10" to "#B83461",
                "lancet2.inner#g11" to "#C33E64",
                "lancet2.middle#g11" to "#BB3762",
                "lancet2.head#g11" to "#B33060",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
            v("ROSE_A-H3-degrade-direct-fonce", "Rose Laetare — A-H3 dégradé direct décalé vers le sombre, du #DD859D au grenat #950956 (étape 30)", mapOf(
                "lancet2.inner#g00" to "#DD859D",
                "lancet2.middle#g00" to "#D87892",
                "lancet2.head#g00" to "#D36B86",
                "lancet2.inner#g01" to "#D97A94",
                "lancet2.middle#g01" to "#D46D88",
                "lancet2.head#g01" to "#CF607D",
                "lancet2.inner#g02" to "#D5708A",
                "lancet2.middle#g02" to "#D0627F",
                "lancet2.head#g02" to "#CB5474",
                "lancet2.inner#g03" to "#D16581",
                "lancet2.middle#g03" to "#CC5676",
                "lancet2.head#g03" to "#C6476B",
                "lancet2.inner#g04" to "#CD5978",
                "lancet2.middle#g04" to "#C74A6D",
                "lancet2.head#g04" to "#C13C63",
                "lancet2.inner#g05" to "#C84D6F",
                "lancet2.middle#g05" to "#C23D64",
                "lancet2.head#g05" to "#BA3662",
                "lancet2.inner#g06" to "#C44065",
                "lancet2.middle#g06" to "#BC3862",
                "lancet2.head#g06" to "#B43160",
                "lancet2.inner#g07" to "#BD3963",
                "lancet2.middle#g07" to "#B53261",
                "lancet2.head#g07" to "#AE2A5E",
                "lancet2.inner#g08" to "#B73361",
                "lancet2.middle#g08" to "#AF2C5E",
                "lancet2.head#g08" to "#A8245C",
                "lancet2.inner#g09" to "#B02D5F",
                "lancet2.middle#g09" to "#A9255C",
                "lancet2.head#g09" to "#A11D5A",
                "lancet2.inner#g10" to "#AB275D",
                "lancet2.middle#g10" to "#A31E5A",
                "lancet2.head#g10" to "#9C1458",
                "lancet2.inner#g11" to "#A4205B",
                "lancet2.middle#g11" to "#9D1658",
                "lancet2.head#g11" to "#950956",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
        )
    }

    /** Étape 31 (4 déc. 2026), avis de Laetitia : le cœur est magnifique tel
     *  quel, la couronne doit le mettre en valeur sans un dégradé aussi
     *  voyant que le sien ; le haut de H2 et H3 fait « trop Barbie ». Pistes :
     *  saturation réduite sur les crans clairs (rose poudré : × 0,80 à la
     *  clarté 0,72 et au-delà, inchangée à 0,56 et en dessous) et aucune
     *  lumière directionnelle sur la couronne (crownLight 0 ; cœur à 20).
     *  Bordure grenat #810C4A / #70083F partout.
     *  K1 : H3 poudrée, sans lumière (haut #D38C9E / #CF7E93 / #CC7187, bas #A4205B / #9D1658 / #950956).
     *  K2 : dégradé discret, environ moitié de l'écart de clarté du cœur
     *  (haut #C9627C / #C65171 / #C33F64, bas #AC285D / #A4205B / #9D1658).
     *  K3 : P2 sans lumière, couronne unie #C93F76 / #BB316A / #AD215F : le
     *  cœur porte seul le dégradé. Références : H3 (étape 30), P2 (étape 28). */
    val ROSE_ABX_PISTES_31: List<Triple<String, String, RosacePalette>> by lazy {
        val r3 = ROSE_ABX_PISTES_25.first { it.first == "ROSE_A-R3-grenat-lumineux" }
        fun v(code: String, nom: String, m: Map<String, String>) = Triple(code, "A",
            r3.third.copy(name = nom, crownQualifiers = true, crownLight = 0.0, overrides = r3.third.overrides + m.mapValues { c(it.value) }))
        listOf(ROSE_ABX_PISTES_30.first { it.first == "ROSE_A-H3-degrade-direct-fonce" },
            ROSE_ABX_PISTES_28.first { it.first == "ROSE_A-P2-rose-profond-bord-grenat" },
            v("ROSE_A-K1-poudre-sans-lumiere", "Rose Laetare — A-K1 H3 en roses poudrés, sans lumière sur la couronne (étape 31)", mapOf(
                "lancet2.inner#g00" to "#D38C9E",
                "lancet2.middle#g00" to "#CF7E93",
                "lancet2.head#g00" to "#CC7187",
                "lancet2.inner#g01" to "#D08095",
                "lancet2.middle#g01" to "#CD7389",
                "lancet2.head#g01" to "#CA657E",
                "lancet2.inner#g02" to "#CD768B",
                "lancet2.middle#g02" to "#CA6780",
                "lancet2.head#g02" to "#C75875",
                "lancet2.inner#g03" to "#CB6A82",
                "lancet2.middle#g03" to "#C85A77",
                "lancet2.head#g03" to "#C4496B",
                "lancet2.inner#g04" to "#C95D79",
                "lancet2.middle#g04" to "#C54D6E",
                "lancet2.head#g04" to "#C13C63",
                "lancet2.inner#g05" to "#C55070",
                "lancet2.middle#g05" to "#C23D64",
                "lancet2.head#g05" to "#BA3662",
                "lancet2.inner#g06" to "#C34165",
                "lancet2.middle#g06" to "#BC3862",
                "lancet2.head#g06" to "#B43160",
                "lancet2.inner#g07" to "#BD3963",
                "lancet2.middle#g07" to "#B53261",
                "lancet2.head#g07" to "#AE2A5E",
                "lancet2.inner#g08" to "#B73361",
                "lancet2.middle#g08" to "#AF2C5E",
                "lancet2.head#g08" to "#A8245C",
                "lancet2.inner#g09" to "#B02D5F",
                "lancet2.middle#g09" to "#A9255C",
                "lancet2.head#g09" to "#A11D5A",
                "lancet2.inner#g10" to "#AB275D",
                "lancet2.middle#g10" to "#A31E5A",
                "lancet2.head#g10" to "#9C1458",
                "lancet2.inner#g11" to "#A4205B",
                "lancet2.middle#g11" to "#9D1658",
                "lancet2.head#g11" to "#950956",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
            v("ROSE_A-K2-degrade-discret", "Rose Laetare — A-K2 dégradé discret (moitié du cœur), roses poudrés, sans lumière (étape 31)", mapOf(
                "lancet2.inner#g00" to "#C9627C",
                "lancet2.middle#g00" to "#C65171",
                "lancet2.head#g00" to "#C33F64",
                "lancet2.inner#g01" to "#C85A77",
                "lancet2.middle#g01" to "#C4496B",
                "lancet2.head#g01" to "#BF3B63",
                "lancet2.inner#g02" to "#C65272",
                "lancet2.middle#g02" to "#C34165",
                "lancet2.head#g02" to "#BC3862",
                "lancet2.inner#g03" to "#C54A6C",
                "lancet2.middle#g03" to "#C03B63",
                "lancet2.head#g03" to "#B83461",
                "lancet2.inner#g04" to "#C34266",
                "lancet2.middle#g04" to "#BC3862",
                "lancet2.head#g04" to "#B43160",
                "lancet2.inner#g05" to "#C13C63",
                "lancet2.middle#g05" to "#B93561",
                "lancet2.head#g05" to "#B12E5F",
                "lancet2.inner#g06" to "#BD3963",
                "lancet2.middle#g06" to "#B53261",
                "lancet2.head#g06" to "#AE2A5E",
                "lancet2.inner#g07" to "#BA3662",
                "lancet2.middle#g07" to "#B22F5F",
                "lancet2.head#g07" to "#AB275D",
                "lancet2.inner#g08" to "#B63361",
                "lancet2.middle#g08" to "#AF2B5E",
                "lancet2.head#g08" to "#A7235C",
                "lancet2.inner#g09" to "#B22F60",
                "lancet2.middle#g09" to "#AB275D",
                "lancet2.head#g09" to "#A31F5B",
                "lancet2.inner#g10" to "#AF2C5E",
                "lancet2.middle#g10" to "#A8245C",
                "lancet2.head#g10" to "#A01B59",
                "lancet2.inner#g11" to "#AC285D",
                "lancet2.middle#g11" to "#A4205B",
                "lancet2.head#g11" to "#9D1658",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
            v("ROSE_A-K3-uni-sans-lumiere", "Rose Laetare — A-K3 P2 sans lumière sur la couronne : le cœur porte seul le dégradé (étape 31)", mapOf(
                "lancet2.inner" to "#C93F76",
                "lancet2.middle" to "#BB316A",
                "lancet2.head" to "#AD215F",
                "spandrel2" to "#810C4A",
                "spandrel2#odd" to "#70083F")),
        )
    }

    /** Étape 32 (6 déc. 2026), après l'avis de l'autre IA sur l'étape 31 :
     *  rendre « roses » les sombres qui entourent les trèfles or (lobes
     *  arch_spandrel et lunules head_lune, #70083F depuis R3), sans les
     *  supprimer. Les teintes proposées par l'autre IA (#922653, #A52B63,
     *  #B32F70) n'atteignent que 80 % de la saturation possible, profil du
     *  rubis #9D2453 jugé « grisé » à l'étape 22 : on garde leurs clartés,
     *  à saturation maximale (échelle des grenats vifs, teinte 356°). Prune
     *  rosé écarté (prune refusé deux fois). Base K2, rien d'autre ne change.
     *  L1 lobes et lunules #950956 (0,44) ; L2 #A70D61 (0,48) ; L3 #B9186D
     *  (0,52) ; L4 lobes #A70D61, lunules #70083F (l'or reste serti sombre) ;
     *  L5 L2 + sombres du cœur (anneau de l'oculus oc_out et pièces entre les
     *  pétales spandrel1.inner) en #950956 ; L6 L2 + ces sombres du cœur en
     *  #A70D61 (même teinte que les lobes). Référence : K2. */
    val ROSE_ABX_PISTES_32: List<Triple<String, String, RosacePalette>> by lazy {
        val k2 = ROSE_ABX_PISTES_31.first { it.first == "ROSE_A-K2-degrade-discret" }
        fun v(code: String, nom: String, m: Map<String, String>) = Triple(code, "A",
            k2.third.copy(name = "Rose Laetare — A-$nom (étape 32)", overrides = k2.third.overrides + m.mapValues { c(it.value) }))
        fun lobes(h: String, lunules: String = h) = mapOf("arch_spandrel" to h, "head_lune" to lunules)
        fun coeur(h: String) = mapOf("oculus.oc_out" to h, "spandrel1.inner" to h)
        listOf(k2,
            v("ROSE_A-L1-lobes-grenat-rose", "L1 lobes et lunules #950956", lobes("#950956")),
            v("ROSE_A-L2-lobes-framboise-profond", "L2 lobes et lunules #A70D61", lobes("#A70D61")),
            v("ROSE_A-L3-lobes-framboise-intense", "L3 lobes et lunules #B9186D", lobes("#B9186D")),
            v("ROSE_A-L4-lobes-seuls", "L4 lobes #A70D61, lunules #70083F", lobes("#A70D61", "#70083F")),
            v("ROSE_A-L5-L2-coeur-950956", "L5 L2 + anneau de l'oculus et pièces entre les pétales #950956", lobes("#A70D61") + coeur("#950956")),
            v("ROSE_A-L6-L2-coeur-A70D61", "L6 L2 + anneau de l'oculus et pièces entre les pétales #A70D61", lobes("#A70D61") + coeur("#A70D61")))
    }

    /** Étape 33 (6 déc. 2026) : la couronne extérieure. Base M0 = L1
     *  (étape 32, retenue : K2 avec lobes et lunules #950956). Une seule zone
     *  change par version, avec des écarts assez marqués pour être lisibles.
     *  Bordure : M1 #B9186D / #A70D61 en alternance (au lieu de #810C4A /
     *  #70083F) ; M2 dégradé vertical #B9186D (haut) → #70083F (bas).
     *  Grandes lancettes (même échelle que K2, roses poudrés, sans lumière) :
     *  M3 deux crans plus claires (haut #CF7E93 / #CC7187 / #C9627C, bas #BB3762 / #B33060 / #AC285D) ;
     *  M4 rayonnantes, écart pied / tête élargi (haut #CF7E93 / #C65171 / #B33060, bas
     *  #BB3762 / #A4205B / #950956) ; M5 têtes plus sombres pour sertir l'or (haut
     *  #C9627C / #C65171 / #AC285D, bas #AC285D / #A4205B / #950956). */
    val ROSE_ABX_PISTES_33: List<Triple<String, String, RosacePalette>> by lazy {
        val l1 = ROSE_ABX_PISTES_32.first { it.first == "ROSE_A-L1-lobes-grenat-rose" }
        fun v(code: String, nom: String, m: Map<String, String>) = Triple(code, "A",
            l1.third.copy(name = "Rose Laetare — A-$nom (étape 33)", overrides = l1.third.overrides + m.mapValues { c(it.value) }))
        listOf(Triple("ROSE_A-M0-L1-reference", "A", l1.third),
            v("ROSE_A-M1-bordure-framboise", "M1 bordure plus vive #B9186D / #A70D61 en alternance", mapOf(
                "spandrel2" to "#B9186D",
                "spandrel2#odd" to "#A70D61")),
            v("ROSE_A-M2-bordure-degradee", "M2 bordure en dégradé vertical #B9186D (haut) → #70083F (bas)", mapOf(
                "spandrel2#g00" to "#B9186D",
                "spandrel2#g01" to "#B21669",
                "spandrel2#g02" to "#AB1564",
                "spandrel2#g03" to "#A41360",
                "spandrel2#g04" to "#9E125C",
                "spandrel2#g05" to "#971058",
                "spandrel2#g06" to "#900F53",
                "spandrel2#g07" to "#8A0E4F",
                "spandrel2#g08" to "#830C4B",
                "spandrel2#g09" to "#7D0B47",
                "spandrel2#g10" to "#760943",
                "spandrel2#g11" to "#70083F")),
            v("ROSE_A-M3-lancettes-plus-claires", "M3 grandes lancettes deux crans plus claires", mapOf(
                "lancet2.inner#g00" to "#CF7E93",
                "lancet2.middle#g00" to "#CC7187",
                "lancet2.head#g00" to "#C9627C",
                "lancet2.inner#g01" to "#CE788E",
                "lancet2.middle#g01" to "#CB6A82",
                "lancet2.head#g01" to "#C85A77",
                "lancet2.inner#g02" to "#CC7288",
                "lancet2.middle#g02" to "#C9637D",
                "lancet2.head#g02" to "#C65272",
                "lancet2.inner#g03" to "#CB6B83",
                "lancet2.middle#g03" to "#C85C78",
                "lancet2.head#g03" to "#C54A6C",
                "lancet2.inner#g04" to "#CA657E",
                "lancet2.middle#g04" to "#C75573",
                "lancet2.head#g04" to "#C34266",
                "lancet2.inner#g05" to "#C95D79",
                "lancet2.middle#g05" to "#C54D6E",
                "lancet2.head#g05" to "#C13C63",
                "lancet2.inner#g06" to "#C75674",
                "lancet2.middle#g06" to "#C44467",
                "lancet2.head#g06" to "#BD3963",
                "lancet2.inner#g07" to "#C64E6F",
                "lancet2.middle#g07" to "#C23D64",
                "lancet2.head#g07" to "#BA3662",
                "lancet2.inner#g08" to "#C44668",
                "lancet2.middle#g08" to "#BE3A63",
                "lancet2.head#g08" to "#B63361",
                "lancet2.inner#g09" to "#C23D64",
                "lancet2.middle#g09" to "#BA3662",
                "lancet2.head#g09" to "#B22F60",
                "lancet2.inner#g10" to "#BF3A63",
                "lancet2.middle#g10" to "#B73361",
                "lancet2.head#g10" to "#AF2C5E",
                "lancet2.inner#g11" to "#BB3762",
                "lancet2.middle#g11" to "#B33060",
                "lancet2.head#g11" to "#AC285D")),
            v("ROSE_A-M4-lancettes-rayonnantes", "M4 grandes lancettes rayonnantes : pied clair, tête sombre", mapOf(
                "lancet2.inner#g00" to "#CF7E93",
                "lancet2.middle#g00" to "#C65171",
                "lancet2.head#g00" to "#B33060",
                "lancet2.inner#g01" to "#CE788E",
                "lancet2.middle#g01" to "#C4496B",
                "lancet2.head#g01" to "#B02C5F",
                "lancet2.inner#g02" to "#CC7288",
                "lancet2.middle#g02" to "#C34165",
                "lancet2.head#g02" to "#AD295D",
                "lancet2.inner#g03" to "#CB6B83",
                "lancet2.middle#g03" to "#C03B63",
                "lancet2.head#g03" to "#A9255C",
                "lancet2.inner#g04" to "#CA657E",
                "lancet2.middle#g04" to "#BC3862",
                "lancet2.head#g04" to "#A5225B",
                "lancet2.inner#g05" to "#C95D79",
                "lancet2.middle#g05" to "#B93561",
                "lancet2.head#g05" to "#A21D5A",
                "lancet2.inner#g06" to "#C75674",
                "lancet2.middle#g06" to "#B53261",
                "lancet2.head#g06" to "#9F1959",
                "lancet2.inner#g07" to "#C64E6F",
                "lancet2.middle#g07" to "#B22F5F",
                "lancet2.head#g07" to "#9C1458",
                "lancet2.inner#g08" to "#C44668",
                "lancet2.middle#g08" to "#AF2B5E",
                "lancet2.head#g08" to "#980E57",
                "lancet2.inner#g09" to "#C23D64",
                "lancet2.middle#g09" to "#AB275D",
                "lancet2.head#g09" to "#950956",
                "lancet2.inner#g10" to "#BF3A63",
                "lancet2.middle#g10" to "#A8245C",
                "lancet2.head#g10" to "#950956",
                "lancet2.inner#g11" to "#BB3762",
                "lancet2.middle#g11" to "#A4205B",
                "lancet2.head#g11" to "#950956")),
            v("ROSE_A-M5-tetes-ecrin", "M5 têtes des grandes lancettes plus sombres, écrin de l'or", mapOf(
                "lancet2.inner#g00" to "#C9627C",
                "lancet2.middle#g00" to "#C65171",
                "lancet2.head#g00" to "#AC285D",
                "lancet2.inner#g01" to "#C85A77",
                "lancet2.middle#g01" to "#C4496B",
                "lancet2.head#g01" to "#A8245C",
                "lancet2.inner#g02" to "#C65272",
                "lancet2.middle#g02" to "#C34165",
                "lancet2.head#g02" to "#A5215B",
                "lancet2.inner#g03" to "#C54A6C",
                "lancet2.middle#g03" to "#C03B63",
                "lancet2.head#g03" to "#A11D5A",
                "lancet2.inner#g04" to "#C34266",
                "lancet2.middle#g04" to "#BC3862",
                "lancet2.head#g04" to "#9E1859",
                "lancet2.inner#g05" to "#C13C63",
                "lancet2.middle#g05" to "#B93561",
                "lancet2.head#g05" to "#9B1357",
                "lancet2.inner#g06" to "#BD3963",
                "lancet2.middle#g06" to "#B53261",
                "lancet2.head#g06" to "#970D57",
                "lancet2.inner#g07" to "#BA3662",
                "lancet2.middle#g07" to "#B22F5F",
                "lancet2.head#g07" to "#950956",
                "lancet2.inner#g08" to "#B63361",
                "lancet2.middle#g08" to "#AF2B5E",
                "lancet2.head#g08" to "#950956",
                "lancet2.inner#g09" to "#B22F60",
                "lancet2.middle#g09" to "#AB275D",
                "lancet2.head#g09" to "#950956",
                "lancet2.inner#g10" to "#AF2C5E",
                "lancet2.middle#g10" to "#A8245C",
                "lancet2.head#g10" to "#950956",
                "lancet2.inner#g11" to "#AC285D",
                "lancet2.middle#g11" to "#A4205B",
                "lancet2.head#g11" to "#950956")),
        )
    }

    /** Étape 34 (6 déc. 2026). Diagnostic après l'étape 33 : la couronne est
     *  passée dans les tons moyens (grandes lancettes 0,46 à 0,63 de clarté,
     *  bordure 0,36 à 0,40, lobes 0,44, grands écoinçons clairs) et n'a plus
     *  de lumière directionnelle depuis l'étape 31 ; T3 (premier « wow »,
     *  étape 13) avait des grandes lancettes à 0,47 / 0,43 / 0,38, bordure,
     *  lobes et écoinçons à 0,32 et une lumière de 20, mais des teintes
     *  grisées (#9D2453, #5A1032). Ici : la structure de valeurs de T3 en
     *  grenats à saturation maximale (teinte 356°, 98 % du maximum :
     *  0,32 #600235, 0,38 #7A0445, 0,42 #8C0550, 0,43 #910553,
     *  0,47 #A4075E, 0,52 #BB0A6D). Cœur et petites lancettes : ceux de M0.
     *  N1 : M0 (L1) avec la lumière de 20 rétablie sur la couronne.
     *  N2 : grandes lancettes #A4075E / #910553 / #7A0445 ; bordure, lobes et
     *  lunules #600235 ; lumière 20.
     *  N3 : N2 avec les grands écoinçons entre les lobes de nouveau sombres
     *  (#600235), comme T3 (effet « écrin » autour du cœur).
     *  N4 : N2 avec des grandes lancettes un cran plus roses (#BB0A6D /
     *  #A4075E / #8C0550). */
    val ROSE_ABX_PISTES_34: List<Triple<String, String, RosacePalette>> by lazy {
        val m0 = ROSE_ABX_PISTES_33.first { it.first == "ROSE_A-M0-L1-reference" }.third
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            m0.copy(name = "Rose Laetare — A-$nom (étape 34)", crownLight = 20.0, overrides = m0.overrides + mm.mapValues { c(it.value) }))
        listOf(Triple("ROSE_A-M0-L1-reference", "A", m0),
            v("ROSE_A-N1-M0-lumiere", "N1 M0 avec lumière 20 sur la couronne", emptyMap()),
            v("ROSE_A-N2-structure-T3-vive", "N2 structure de T3 en grenats vifs", mapOf(
                "lancet2.inner#g00" to "#A4075E",
                "lancet2.inner#g01" to "#A4075E",
                "lancet2.inner#g02" to "#A4075E",
                "lancet2.inner#g03" to "#A4075E",
                "lancet2.inner#g04" to "#A4075E",
                "lancet2.inner#g05" to "#A4075E",
                "lancet2.inner#g06" to "#A4075E",
                "lancet2.inner#g07" to "#A4075E",
                "lancet2.inner#g08" to "#A4075E",
                "lancet2.inner#g09" to "#A4075E",
                "lancet2.inner#g10" to "#A4075E",
                "lancet2.inner#g11" to "#A4075E",
                "lancet2.middle#g00" to "#910553",
                "lancet2.middle#g01" to "#910553",
                "lancet2.middle#g02" to "#910553",
                "lancet2.middle#g03" to "#910553",
                "lancet2.middle#g04" to "#910553",
                "lancet2.middle#g05" to "#910553",
                "lancet2.middle#g06" to "#910553",
                "lancet2.middle#g07" to "#910553",
                "lancet2.middle#g08" to "#910553",
                "lancet2.middle#g09" to "#910553",
                "lancet2.middle#g10" to "#910553",
                "lancet2.middle#g11" to "#910553",
                "lancet2.head#g00" to "#7A0445",
                "lancet2.head#g01" to "#7A0445",
                "lancet2.head#g02" to "#7A0445",
                "lancet2.head#g03" to "#7A0445",
                "lancet2.head#g04" to "#7A0445",
                "lancet2.head#g05" to "#7A0445",
                "lancet2.head#g06" to "#7A0445",
                "lancet2.head#g07" to "#7A0445",
                "lancet2.head#g08" to "#7A0445",
                "lancet2.head#g09" to "#7A0445",
                "lancet2.head#g10" to "#7A0445",
                "lancet2.head#g11" to "#7A0445",
                "spandrel2" to "#600235",
                "spandrel2#odd" to "#600235",
                "arch_spandrel" to "#600235",
                "head_lune" to "#600235")),
            v("ROSE_A-N3-N2-ecoincons-sombres", "N3 N2 avec écoinçons sombres", mapOf(
                "lancet2.inner#g00" to "#A4075E",
                "lancet2.inner#g01" to "#A4075E",
                "lancet2.inner#g02" to "#A4075E",
                "lancet2.inner#g03" to "#A4075E",
                "lancet2.inner#g04" to "#A4075E",
                "lancet2.inner#g05" to "#A4075E",
                "lancet2.inner#g06" to "#A4075E",
                "lancet2.inner#g07" to "#A4075E",
                "lancet2.inner#g08" to "#A4075E",
                "lancet2.inner#g09" to "#A4075E",
                "lancet2.inner#g10" to "#A4075E",
                "lancet2.inner#g11" to "#A4075E",
                "lancet2.middle#g00" to "#910553",
                "lancet2.middle#g01" to "#910553",
                "lancet2.middle#g02" to "#910553",
                "lancet2.middle#g03" to "#910553",
                "lancet2.middle#g04" to "#910553",
                "lancet2.middle#g05" to "#910553",
                "lancet2.middle#g06" to "#910553",
                "lancet2.middle#g07" to "#910553",
                "lancet2.middle#g08" to "#910553",
                "lancet2.middle#g09" to "#910553",
                "lancet2.middle#g10" to "#910553",
                "lancet2.middle#g11" to "#910553",
                "lancet2.head#g00" to "#7A0445",
                "lancet2.head#g01" to "#7A0445",
                "lancet2.head#g02" to "#7A0445",
                "lancet2.head#g03" to "#7A0445",
                "lancet2.head#g04" to "#7A0445",
                "lancet2.head#g05" to "#7A0445",
                "lancet2.head#g06" to "#7A0445",
                "lancet2.head#g07" to "#7A0445",
                "lancet2.head#g08" to "#7A0445",
                "lancet2.head#g09" to "#7A0445",
                "lancet2.head#g10" to "#7A0445",
                "lancet2.head#g11" to "#7A0445",
                "spandrel2" to "#600235",
                "spandrel2#odd" to "#600235",
                "arch_spandrel" to "#600235",
                "head_lune" to "#600235",
                "spandrel1.outer" to "#600235",
                "spandrel1.outer#g00" to "#600235",
                "spandrel1.outer#g01" to "#600235",
                "spandrel1.outer#g02" to "#600235",
                "spandrel1.outer#g03" to "#600235",
                "spandrel1.outer#g04" to "#600235",
                "spandrel1.outer#g05" to "#600235",
                "spandrel1.outer#g06" to "#600235",
                "spandrel1.outer#g07" to "#600235",
                "spandrel1.outer#g08" to "#600235",
                "spandrel1.outer#g09" to "#600235",
                "spandrel1.outer#g10" to "#600235",
                "spandrel1.outer#g11" to "#600235",
                "spandrel1.outer#g12" to "#600235",
                "spandrel1.outer#g13" to "#600235",
                "spandrel1.outer#g14" to "#600235",
                "spandrel1.outer#g15" to "#600235",
                "spandrel1.outer#g16" to "#600235",
                "spandrel1.outer#g17" to "#600235",
                "spandrel1.outer#g18" to "#600235",
                "spandrel1.outer#g19" to "#600235",
                "spandrel1.outer#g20" to "#600235",
                "spandrel1.outer#g21" to "#600235",
                "spandrel1.outer#g22" to "#600235",
                "spandrel1.outer#g23" to "#600235")),
            v("ROSE_A-N4-N2-lancettes-plus-roses", "N4 N2 avec grandes lancettes plus roses", mapOf(
                "lancet2.inner#g00" to "#BB0A6D",
                "lancet2.inner#g01" to "#BB0A6D",
                "lancet2.inner#g02" to "#BB0A6D",
                "lancet2.inner#g03" to "#BB0A6D",
                "lancet2.inner#g04" to "#BB0A6D",
                "lancet2.inner#g05" to "#BB0A6D",
                "lancet2.inner#g06" to "#BB0A6D",
                "lancet2.inner#g07" to "#BB0A6D",
                "lancet2.inner#g08" to "#BB0A6D",
                "lancet2.inner#g09" to "#BB0A6D",
                "lancet2.inner#g10" to "#BB0A6D",
                "lancet2.inner#g11" to "#BB0A6D",
                "lancet2.middle#g00" to "#A4075E",
                "lancet2.middle#g01" to "#A4075E",
                "lancet2.middle#g02" to "#A4075E",
                "lancet2.middle#g03" to "#A4075E",
                "lancet2.middle#g04" to "#A4075E",
                "lancet2.middle#g05" to "#A4075E",
                "lancet2.middle#g06" to "#A4075E",
                "lancet2.middle#g07" to "#A4075E",
                "lancet2.middle#g08" to "#A4075E",
                "lancet2.middle#g09" to "#A4075E",
                "lancet2.middle#g10" to "#A4075E",
                "lancet2.middle#g11" to "#A4075E",
                "lancet2.head#g00" to "#8C0550",
                "lancet2.head#g01" to "#8C0550",
                "lancet2.head#g02" to "#8C0550",
                "lancet2.head#g03" to "#8C0550",
                "lancet2.head#g04" to "#8C0550",
                "lancet2.head#g05" to "#8C0550",
                "lancet2.head#g06" to "#8C0550",
                "lancet2.head#g07" to "#8C0550",
                "lancet2.head#g08" to "#8C0550",
                "lancet2.head#g09" to "#8C0550",
                "lancet2.head#g10" to "#8C0550",
                "lancet2.head#g11" to "#8C0550",
                "spandrel2" to "#600235",
                "spandrel2#odd" to "#600235",
                "arch_spandrel" to "#600235",
                "head_lune" to "#600235")))
    }

    /** Étape 35 (6 déc. 2026). Le cœur (fleur, anneau, croix de pétales,
     *  petites lancettes) et l'or sont figés ; changent : grandes lancettes
     *  (pied / milieu / tête), lobes et lunules, grands écoinçons entre les
     *  lobes, bordure. Lumière de la couronne 0 partout (conditions égales).
     *  Base M0 (étape 33).
     *  Écrins de Claude (le rose laissé au seul cœur) :
     *  E1 sombre : lancettes #600235 / #54002D / #4B0128, lobes #54002D,
     *  écoinçons #4B0128, bordure #3A021E.
     *  E2 clair : lancettes en verre nacré #F5EBEF / #F0E4E9 / #EBDDE3 ; lobes,
     *  écoinçons et bordure grenat #740D3F (le grenat de la C2).
     *  E3 or : lancettes #F4D489 (or pâle de la C2) / #EFCC83, têtes
     *  #740D3F (écrin des trèfles) ; lobes, écoinçons, bordure #740D3F.
     *  Brief de l'autre IA (6 déc.) :
     *  A rose quartz : lancettes #D79EB8 / #CF93AF / #C789A6, lobes framboise
     *  #C3486F, écoinçons grenat violacé #6B1346, bordure #600235.
     *  B joie framboise : lancettes #DD7090 / #D76386 / #CF577D, lobes
     *  #AE205B, écoinçons prune framboisé #692550, bordure #6B1346.
     *  C mauve : lancettes #B688A6 / #AF7D9E / #A77395, lobes #C3486F,
     *  écoinçons prune #5E2854, bordure prune grenat #521539.
     *  D écrin : lancettes de A, lobes #AE205B, écoinçons #521539,
     *  bordure sombre #430A25.
     *  F (piste 5, luminosité maximale au milieu) : M0 avec lancettes
     *  #B74771 / #C66B89 / #A62F5F (pied 0,56, milieu 0,64, tête 0,50). Le dégradé
     *  inversé (autre option de la piste 5) a été écarté à l'étape 29. */
    val ROSE_ABX_PISTES_35: List<Triple<String, String, RosacePalette>> by lazy {
        val m0 = ROSE_ABX_PISTES_33.first { it.first == "ROSE_A-M0-L1-reference" }.third
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            m0.copy(name = "Rose Laetare — A-$nom (étape 35)", overrides = m0.overrides + mm.mapValues { c(it.value) }))
        listOf(Triple("ROSE_A-M0-L1-reference", "A", m0),
            v("ROSE_A-E1-ecrin-sombre", "E1 écrin sombre (Claude)", mapOf(
                "lancet2.inner" to "#600235",
                "lancet2.inner#g00" to "#600235",
                "lancet2.inner#g01" to "#600235",
                "lancet2.inner#g02" to "#600235",
                "lancet2.inner#g03" to "#600235",
                "lancet2.inner#g04" to "#600235",
                "lancet2.inner#g05" to "#600235",
                "lancet2.inner#g06" to "#600235",
                "lancet2.inner#g07" to "#600235",
                "lancet2.inner#g08" to "#600235",
                "lancet2.inner#g09" to "#600235",
                "lancet2.inner#g10" to "#600235",
                "lancet2.inner#g11" to "#600235",
                "lancet2.middle" to "#54002D",
                "lancet2.middle#g00" to "#54002D",
                "lancet2.middle#g01" to "#54002D",
                "lancet2.middle#g02" to "#54002D",
                "lancet2.middle#g03" to "#54002D",
                "lancet2.middle#g04" to "#54002D",
                "lancet2.middle#g05" to "#54002D",
                "lancet2.middle#g06" to "#54002D",
                "lancet2.middle#g07" to "#54002D",
                "lancet2.middle#g08" to "#54002D",
                "lancet2.middle#g09" to "#54002D",
                "lancet2.middle#g10" to "#54002D",
                "lancet2.middle#g11" to "#54002D",
                "lancet2.head" to "#4B0128",
                "lancet2.head#g00" to "#4B0128",
                "lancet2.head#g01" to "#4B0128",
                "lancet2.head#g02" to "#4B0128",
                "lancet2.head#g03" to "#4B0128",
                "lancet2.head#g04" to "#4B0128",
                "lancet2.head#g05" to "#4B0128",
                "lancet2.head#g06" to "#4B0128",
                "lancet2.head#g07" to "#4B0128",
                "lancet2.head#g08" to "#4B0128",
                "lancet2.head#g09" to "#4B0128",
                "lancet2.head#g10" to "#4B0128",
                "lancet2.head#g11" to "#4B0128",
                "arch_spandrel" to "#54002D",
                "head_lune" to "#54002D",
                "spandrel1.outer" to "#4B0128",
                "spandrel1.outer#g00" to "#4B0128",
                "spandrel1.outer#g01" to "#4B0128",
                "spandrel1.outer#g02" to "#4B0128",
                "spandrel1.outer#g03" to "#4B0128",
                "spandrel1.outer#g04" to "#4B0128",
                "spandrel1.outer#g05" to "#4B0128",
                "spandrel1.outer#g06" to "#4B0128",
                "spandrel1.outer#g07" to "#4B0128",
                "spandrel1.outer#g08" to "#4B0128",
                "spandrel1.outer#g09" to "#4B0128",
                "spandrel1.outer#g10" to "#4B0128",
                "spandrel1.outer#g11" to "#4B0128",
                "spandrel1.outer#g12" to "#4B0128",
                "spandrel1.outer#g13" to "#4B0128",
                "spandrel1.outer#g14" to "#4B0128",
                "spandrel1.outer#g15" to "#4B0128",
                "spandrel1.outer#g16" to "#4B0128",
                "spandrel1.outer#g17" to "#4B0128",
                "spandrel1.outer#g18" to "#4B0128",
                "spandrel1.outer#g19" to "#4B0128",
                "spandrel1.outer#g20" to "#4B0128",
                "spandrel1.outer#g21" to "#4B0128",
                "spandrel1.outer#g22" to "#4B0128",
                "spandrel1.outer#g23" to "#4B0128",
                "spandrel2" to "#3A021E",
                "spandrel2#odd" to "#3A021E")),
            v("ROSE_A-E2-ecrin-clair", "E2 écrin clair, verre nacré et structure grenat (Claude)", mapOf(
                "lancet2.inner" to "#F5EBEF",
                "lancet2.inner#g00" to "#F5EBEF",
                "lancet2.inner#g01" to "#F5EBEF",
                "lancet2.inner#g02" to "#F5EBEF",
                "lancet2.inner#g03" to "#F5EBEF",
                "lancet2.inner#g04" to "#F5EBEF",
                "lancet2.inner#g05" to "#F5EBEF",
                "lancet2.inner#g06" to "#F5EBEF",
                "lancet2.inner#g07" to "#F5EBEF",
                "lancet2.inner#g08" to "#F5EBEF",
                "lancet2.inner#g09" to "#F5EBEF",
                "lancet2.inner#g10" to "#F5EBEF",
                "lancet2.inner#g11" to "#F5EBEF",
                "lancet2.middle" to "#F0E4E9",
                "lancet2.middle#g00" to "#F0E4E9",
                "lancet2.middle#g01" to "#F0E4E9",
                "lancet2.middle#g02" to "#F0E4E9",
                "lancet2.middle#g03" to "#F0E4E9",
                "lancet2.middle#g04" to "#F0E4E9",
                "lancet2.middle#g05" to "#F0E4E9",
                "lancet2.middle#g06" to "#F0E4E9",
                "lancet2.middle#g07" to "#F0E4E9",
                "lancet2.middle#g08" to "#F0E4E9",
                "lancet2.middle#g09" to "#F0E4E9",
                "lancet2.middle#g10" to "#F0E4E9",
                "lancet2.middle#g11" to "#F0E4E9",
                "lancet2.head" to "#EBDDE3",
                "lancet2.head#g00" to "#EBDDE3",
                "lancet2.head#g01" to "#EBDDE3",
                "lancet2.head#g02" to "#EBDDE3",
                "lancet2.head#g03" to "#EBDDE3",
                "lancet2.head#g04" to "#EBDDE3",
                "lancet2.head#g05" to "#EBDDE3",
                "lancet2.head#g06" to "#EBDDE3",
                "lancet2.head#g07" to "#EBDDE3",
                "lancet2.head#g08" to "#EBDDE3",
                "lancet2.head#g09" to "#EBDDE3",
                "lancet2.head#g10" to "#EBDDE3",
                "lancet2.head#g11" to "#EBDDE3",
                "arch_spandrel" to "#740D3F",
                "head_lune" to "#740D3F",
                "spandrel1.outer" to "#740D3F",
                "spandrel1.outer#g00" to "#740D3F",
                "spandrel1.outer#g01" to "#740D3F",
                "spandrel1.outer#g02" to "#740D3F",
                "spandrel1.outer#g03" to "#740D3F",
                "spandrel1.outer#g04" to "#740D3F",
                "spandrel1.outer#g05" to "#740D3F",
                "spandrel1.outer#g06" to "#740D3F",
                "spandrel1.outer#g07" to "#740D3F",
                "spandrel1.outer#g08" to "#740D3F",
                "spandrel1.outer#g09" to "#740D3F",
                "spandrel1.outer#g10" to "#740D3F",
                "spandrel1.outer#g11" to "#740D3F",
                "spandrel1.outer#g12" to "#740D3F",
                "spandrel1.outer#g13" to "#740D3F",
                "spandrel1.outer#g14" to "#740D3F",
                "spandrel1.outer#g15" to "#740D3F",
                "spandrel1.outer#g16" to "#740D3F",
                "spandrel1.outer#g17" to "#740D3F",
                "spandrel1.outer#g18" to "#740D3F",
                "spandrel1.outer#g19" to "#740D3F",
                "spandrel1.outer#g20" to "#740D3F",
                "spandrel1.outer#g21" to "#740D3F",
                "spandrel1.outer#g22" to "#740D3F",
                "spandrel1.outer#g23" to "#740D3F",
                "spandrel2" to "#740D3F",
                "spandrel2#odd" to "#740D3F")),
            v("ROSE_A-E3-ecrin-or", "E3 écrin or pâle (Claude)", mapOf(
                "lancet2.inner" to "#F4D489",
                "lancet2.inner#g00" to "#F4D489",
                "lancet2.inner#g01" to "#F4D489",
                "lancet2.inner#g02" to "#F4D489",
                "lancet2.inner#g03" to "#F4D489",
                "lancet2.inner#g04" to "#F4D489",
                "lancet2.inner#g05" to "#F4D489",
                "lancet2.inner#g06" to "#F4D489",
                "lancet2.inner#g07" to "#F4D489",
                "lancet2.inner#g08" to "#F4D489",
                "lancet2.inner#g09" to "#F4D489",
                "lancet2.inner#g10" to "#F4D489",
                "lancet2.inner#g11" to "#F4D489",
                "lancet2.middle" to "#EFCC83",
                "lancet2.middle#g00" to "#EFCC83",
                "lancet2.middle#g01" to "#EFCC83",
                "lancet2.middle#g02" to "#EFCC83",
                "lancet2.middle#g03" to "#EFCC83",
                "lancet2.middle#g04" to "#EFCC83",
                "lancet2.middle#g05" to "#EFCC83",
                "lancet2.middle#g06" to "#EFCC83",
                "lancet2.middle#g07" to "#EFCC83",
                "lancet2.middle#g08" to "#EFCC83",
                "lancet2.middle#g09" to "#EFCC83",
                "lancet2.middle#g10" to "#EFCC83",
                "lancet2.middle#g11" to "#EFCC83",
                "lancet2.head" to "#740D3F",
                "lancet2.head#g00" to "#740D3F",
                "lancet2.head#g01" to "#740D3F",
                "lancet2.head#g02" to "#740D3F",
                "lancet2.head#g03" to "#740D3F",
                "lancet2.head#g04" to "#740D3F",
                "lancet2.head#g05" to "#740D3F",
                "lancet2.head#g06" to "#740D3F",
                "lancet2.head#g07" to "#740D3F",
                "lancet2.head#g08" to "#740D3F",
                "lancet2.head#g09" to "#740D3F",
                "lancet2.head#g10" to "#740D3F",
                "lancet2.head#g11" to "#740D3F",
                "arch_spandrel" to "#740D3F",
                "head_lune" to "#740D3F",
                "spandrel1.outer" to "#740D3F",
                "spandrel1.outer#g00" to "#740D3F",
                "spandrel1.outer#g01" to "#740D3F",
                "spandrel1.outer#g02" to "#740D3F",
                "spandrel1.outer#g03" to "#740D3F",
                "spandrel1.outer#g04" to "#740D3F",
                "spandrel1.outer#g05" to "#740D3F",
                "spandrel1.outer#g06" to "#740D3F",
                "spandrel1.outer#g07" to "#740D3F",
                "spandrel1.outer#g08" to "#740D3F",
                "spandrel1.outer#g09" to "#740D3F",
                "spandrel1.outer#g10" to "#740D3F",
                "spandrel1.outer#g11" to "#740D3F",
                "spandrel1.outer#g12" to "#740D3F",
                "spandrel1.outer#g13" to "#740D3F",
                "spandrel1.outer#g14" to "#740D3F",
                "spandrel1.outer#g15" to "#740D3F",
                "spandrel1.outer#g16" to "#740D3F",
                "spandrel1.outer#g17" to "#740D3F",
                "spandrel1.outer#g18" to "#740D3F",
                "spandrel1.outer#g19" to "#740D3F",
                "spandrel1.outer#g20" to "#740D3F",
                "spandrel1.outer#g21" to "#740D3F",
                "spandrel1.outer#g22" to "#740D3F",
                "spandrel1.outer#g23" to "#740D3F",
                "spandrel2" to "#740D3F",
                "spandrel2#odd" to "#740D3F")),
            v("ROSE_A-A-quartz-lumineux", "A rose quartz lumineux (autre IA)", mapOf(
                "lancet2.inner" to "#D79EB8",
                "lancet2.inner#g00" to "#D79EB8",
                "lancet2.inner#g01" to "#D79EB8",
                "lancet2.inner#g02" to "#D79EB8",
                "lancet2.inner#g03" to "#D79EB8",
                "lancet2.inner#g04" to "#D79EB8",
                "lancet2.inner#g05" to "#D79EB8",
                "lancet2.inner#g06" to "#D79EB8",
                "lancet2.inner#g07" to "#D79EB8",
                "lancet2.inner#g08" to "#D79EB8",
                "lancet2.inner#g09" to "#D79EB8",
                "lancet2.inner#g10" to "#D79EB8",
                "lancet2.inner#g11" to "#D79EB8",
                "lancet2.middle" to "#CF93AF",
                "lancet2.middle#g00" to "#CF93AF",
                "lancet2.middle#g01" to "#CF93AF",
                "lancet2.middle#g02" to "#CF93AF",
                "lancet2.middle#g03" to "#CF93AF",
                "lancet2.middle#g04" to "#CF93AF",
                "lancet2.middle#g05" to "#CF93AF",
                "lancet2.middle#g06" to "#CF93AF",
                "lancet2.middle#g07" to "#CF93AF",
                "lancet2.middle#g08" to "#CF93AF",
                "lancet2.middle#g09" to "#CF93AF",
                "lancet2.middle#g10" to "#CF93AF",
                "lancet2.middle#g11" to "#CF93AF",
                "lancet2.head" to "#C789A6",
                "lancet2.head#g00" to "#C789A6",
                "lancet2.head#g01" to "#C789A6",
                "lancet2.head#g02" to "#C789A6",
                "lancet2.head#g03" to "#C789A6",
                "lancet2.head#g04" to "#C789A6",
                "lancet2.head#g05" to "#C789A6",
                "lancet2.head#g06" to "#C789A6",
                "lancet2.head#g07" to "#C789A6",
                "lancet2.head#g08" to "#C789A6",
                "lancet2.head#g09" to "#C789A6",
                "lancet2.head#g10" to "#C789A6",
                "lancet2.head#g11" to "#C789A6",
                "arch_spandrel" to "#C3486F",
                "head_lune" to "#C3486F",
                "spandrel1.outer" to "#6B1346",
                "spandrel1.outer#g00" to "#6B1346",
                "spandrel1.outer#g01" to "#6B1346",
                "spandrel1.outer#g02" to "#6B1346",
                "spandrel1.outer#g03" to "#6B1346",
                "spandrel1.outer#g04" to "#6B1346",
                "spandrel1.outer#g05" to "#6B1346",
                "spandrel1.outer#g06" to "#6B1346",
                "spandrel1.outer#g07" to "#6B1346",
                "spandrel1.outer#g08" to "#6B1346",
                "spandrel1.outer#g09" to "#6B1346",
                "spandrel1.outer#g10" to "#6B1346",
                "spandrel1.outer#g11" to "#6B1346",
                "spandrel1.outer#g12" to "#6B1346",
                "spandrel1.outer#g13" to "#6B1346",
                "spandrel1.outer#g14" to "#6B1346",
                "spandrel1.outer#g15" to "#6B1346",
                "spandrel1.outer#g16" to "#6B1346",
                "spandrel1.outer#g17" to "#6B1346",
                "spandrel1.outer#g18" to "#6B1346",
                "spandrel1.outer#g19" to "#6B1346",
                "spandrel1.outer#g20" to "#6B1346",
                "spandrel1.outer#g21" to "#6B1346",
                "spandrel1.outer#g22" to "#6B1346",
                "spandrel1.outer#g23" to "#6B1346",
                "spandrel2" to "#600235",
                "spandrel2#odd" to "#600235")),
            v("ROSE_A-B-joie-framboise", "B joie framboise (autre IA)", mapOf(
                "lancet2.inner" to "#DD7090",
                "lancet2.inner#g00" to "#DD7090",
                "lancet2.inner#g01" to "#DD7090",
                "lancet2.inner#g02" to "#DD7090",
                "lancet2.inner#g03" to "#DD7090",
                "lancet2.inner#g04" to "#DD7090",
                "lancet2.inner#g05" to "#DD7090",
                "lancet2.inner#g06" to "#DD7090",
                "lancet2.inner#g07" to "#DD7090",
                "lancet2.inner#g08" to "#DD7090",
                "lancet2.inner#g09" to "#DD7090",
                "lancet2.inner#g10" to "#DD7090",
                "lancet2.inner#g11" to "#DD7090",
                "lancet2.middle" to "#D76386",
                "lancet2.middle#g00" to "#D76386",
                "lancet2.middle#g01" to "#D76386",
                "lancet2.middle#g02" to "#D76386",
                "lancet2.middle#g03" to "#D76386",
                "lancet2.middle#g04" to "#D76386",
                "lancet2.middle#g05" to "#D76386",
                "lancet2.middle#g06" to "#D76386",
                "lancet2.middle#g07" to "#D76386",
                "lancet2.middle#g08" to "#D76386",
                "lancet2.middle#g09" to "#D76386",
                "lancet2.middle#g10" to "#D76386",
                "lancet2.middle#g11" to "#D76386",
                "lancet2.head" to "#CF577D",
                "lancet2.head#g00" to "#CF577D",
                "lancet2.head#g01" to "#CF577D",
                "lancet2.head#g02" to "#CF577D",
                "lancet2.head#g03" to "#CF577D",
                "lancet2.head#g04" to "#CF577D",
                "lancet2.head#g05" to "#CF577D",
                "lancet2.head#g06" to "#CF577D",
                "lancet2.head#g07" to "#CF577D",
                "lancet2.head#g08" to "#CF577D",
                "lancet2.head#g09" to "#CF577D",
                "lancet2.head#g10" to "#CF577D",
                "lancet2.head#g11" to "#CF577D",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel1.outer" to "#692550",
                "spandrel1.outer#g00" to "#692550",
                "spandrel1.outer#g01" to "#692550",
                "spandrel1.outer#g02" to "#692550",
                "spandrel1.outer#g03" to "#692550",
                "spandrel1.outer#g04" to "#692550",
                "spandrel1.outer#g05" to "#692550",
                "spandrel1.outer#g06" to "#692550",
                "spandrel1.outer#g07" to "#692550",
                "spandrel1.outer#g08" to "#692550",
                "spandrel1.outer#g09" to "#692550",
                "spandrel1.outer#g10" to "#692550",
                "spandrel1.outer#g11" to "#692550",
                "spandrel1.outer#g12" to "#692550",
                "spandrel1.outer#g13" to "#692550",
                "spandrel1.outer#g14" to "#692550",
                "spandrel1.outer#g15" to "#692550",
                "spandrel1.outer#g16" to "#692550",
                "spandrel1.outer#g17" to "#692550",
                "spandrel1.outer#g18" to "#692550",
                "spandrel1.outer#g19" to "#692550",
                "spandrel1.outer#g20" to "#692550",
                "spandrel1.outer#g21" to "#692550",
                "spandrel1.outer#g22" to "#692550",
                "spandrel1.outer#g23" to "#692550",
                "spandrel2" to "#6B1346",
                "spandrel2#odd" to "#6B1346")),
            v("ROSE_A-C-mauve-precieux", "C rose mauve précieux (autre IA)", mapOf(
                "lancet2.inner" to "#B688A6",
                "lancet2.inner#g00" to "#B688A6",
                "lancet2.inner#g01" to "#B688A6",
                "lancet2.inner#g02" to "#B688A6",
                "lancet2.inner#g03" to "#B688A6",
                "lancet2.inner#g04" to "#B688A6",
                "lancet2.inner#g05" to "#B688A6",
                "lancet2.inner#g06" to "#B688A6",
                "lancet2.inner#g07" to "#B688A6",
                "lancet2.inner#g08" to "#B688A6",
                "lancet2.inner#g09" to "#B688A6",
                "lancet2.inner#g10" to "#B688A6",
                "lancet2.inner#g11" to "#B688A6",
                "lancet2.middle" to "#AF7D9E",
                "lancet2.middle#g00" to "#AF7D9E",
                "lancet2.middle#g01" to "#AF7D9E",
                "lancet2.middle#g02" to "#AF7D9E",
                "lancet2.middle#g03" to "#AF7D9E",
                "lancet2.middle#g04" to "#AF7D9E",
                "lancet2.middle#g05" to "#AF7D9E",
                "lancet2.middle#g06" to "#AF7D9E",
                "lancet2.middle#g07" to "#AF7D9E",
                "lancet2.middle#g08" to "#AF7D9E",
                "lancet2.middle#g09" to "#AF7D9E",
                "lancet2.middle#g10" to "#AF7D9E",
                "lancet2.middle#g11" to "#AF7D9E",
                "lancet2.head" to "#A77395",
                "lancet2.head#g00" to "#A77395",
                "lancet2.head#g01" to "#A77395",
                "lancet2.head#g02" to "#A77395",
                "lancet2.head#g03" to "#A77395",
                "lancet2.head#g04" to "#A77395",
                "lancet2.head#g05" to "#A77395",
                "lancet2.head#g06" to "#A77395",
                "lancet2.head#g07" to "#A77395",
                "lancet2.head#g08" to "#A77395",
                "lancet2.head#g09" to "#A77395",
                "lancet2.head#g10" to "#A77395",
                "lancet2.head#g11" to "#A77395",
                "arch_spandrel" to "#C3486F",
                "head_lune" to "#C3486F",
                "spandrel1.outer" to "#5E2854",
                "spandrel1.outer#g00" to "#5E2854",
                "spandrel1.outer#g01" to "#5E2854",
                "spandrel1.outer#g02" to "#5E2854",
                "spandrel1.outer#g03" to "#5E2854",
                "spandrel1.outer#g04" to "#5E2854",
                "spandrel1.outer#g05" to "#5E2854",
                "spandrel1.outer#g06" to "#5E2854",
                "spandrel1.outer#g07" to "#5E2854",
                "spandrel1.outer#g08" to "#5E2854",
                "spandrel1.outer#g09" to "#5E2854",
                "spandrel1.outer#g10" to "#5E2854",
                "spandrel1.outer#g11" to "#5E2854",
                "spandrel1.outer#g12" to "#5E2854",
                "spandrel1.outer#g13" to "#5E2854",
                "spandrel1.outer#g14" to "#5E2854",
                "spandrel1.outer#g15" to "#5E2854",
                "spandrel1.outer#g16" to "#5E2854",
                "spandrel1.outer#g17" to "#5E2854",
                "spandrel1.outer#g18" to "#5E2854",
                "spandrel1.outer#g19" to "#5E2854",
                "spandrel1.outer#g20" to "#5E2854",
                "spandrel1.outer#g21" to "#5E2854",
                "spandrel1.outer#g22" to "#5E2854",
                "spandrel1.outer#g23" to "#5E2854",
                "spandrel2" to "#521539",
                "spandrel2#odd" to "#521539")),
            v("ROSE_A-D-coeur-dans-son-ecrin", "D le cœur dans son écrin (autre IA)", mapOf(
                "lancet2.inner" to "#D79EB8",
                "lancet2.inner#g00" to "#D79EB8",
                "lancet2.inner#g01" to "#D79EB8",
                "lancet2.inner#g02" to "#D79EB8",
                "lancet2.inner#g03" to "#D79EB8",
                "lancet2.inner#g04" to "#D79EB8",
                "lancet2.inner#g05" to "#D79EB8",
                "lancet2.inner#g06" to "#D79EB8",
                "lancet2.inner#g07" to "#D79EB8",
                "lancet2.inner#g08" to "#D79EB8",
                "lancet2.inner#g09" to "#D79EB8",
                "lancet2.inner#g10" to "#D79EB8",
                "lancet2.inner#g11" to "#D79EB8",
                "lancet2.middle" to "#CF93AF",
                "lancet2.middle#g00" to "#CF93AF",
                "lancet2.middle#g01" to "#CF93AF",
                "lancet2.middle#g02" to "#CF93AF",
                "lancet2.middle#g03" to "#CF93AF",
                "lancet2.middle#g04" to "#CF93AF",
                "lancet2.middle#g05" to "#CF93AF",
                "lancet2.middle#g06" to "#CF93AF",
                "lancet2.middle#g07" to "#CF93AF",
                "lancet2.middle#g08" to "#CF93AF",
                "lancet2.middle#g09" to "#CF93AF",
                "lancet2.middle#g10" to "#CF93AF",
                "lancet2.middle#g11" to "#CF93AF",
                "lancet2.head" to "#C789A6",
                "lancet2.head#g00" to "#C789A6",
                "lancet2.head#g01" to "#C789A6",
                "lancet2.head#g02" to "#C789A6",
                "lancet2.head#g03" to "#C789A6",
                "lancet2.head#g04" to "#C789A6",
                "lancet2.head#g05" to "#C789A6",
                "lancet2.head#g06" to "#C789A6",
                "lancet2.head#g07" to "#C789A6",
                "lancet2.head#g08" to "#C789A6",
                "lancet2.head#g09" to "#C789A6",
                "lancet2.head#g10" to "#C789A6",
                "lancet2.head#g11" to "#C789A6",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel1.outer" to "#521539",
                "spandrel1.outer#g00" to "#521539",
                "spandrel1.outer#g01" to "#521539",
                "spandrel1.outer#g02" to "#521539",
                "spandrel1.outer#g03" to "#521539",
                "spandrel1.outer#g04" to "#521539",
                "spandrel1.outer#g05" to "#521539",
                "spandrel1.outer#g06" to "#521539",
                "spandrel1.outer#g07" to "#521539",
                "spandrel1.outer#g08" to "#521539",
                "spandrel1.outer#g09" to "#521539",
                "spandrel1.outer#g10" to "#521539",
                "spandrel1.outer#g11" to "#521539",
                "spandrel1.outer#g12" to "#521539",
                "spandrel1.outer#g13" to "#521539",
                "spandrel1.outer#g14" to "#521539",
                "spandrel1.outer#g15" to "#521539",
                "spandrel1.outer#g16" to "#521539",
                "spandrel1.outer#g17" to "#521539",
                "spandrel1.outer#g18" to "#521539",
                "spandrel1.outer#g19" to "#521539",
                "spandrel1.outer#g20" to "#521539",
                "spandrel1.outer#g21" to "#521539",
                "spandrel1.outer#g22" to "#521539",
                "spandrel1.outer#g23" to "#521539",
                "spandrel2" to "#430A25",
                "spandrel2#odd" to "#430A25")),
            v("ROSE_A-F-lancettes-milieu-lumineux", "F grandes lancettes au milieu lumineux (autre IA, piste 5)", mapOf(
                "lancet2.inner" to "#B74771",
                "lancet2.inner#g00" to "#B74771",
                "lancet2.inner#g01" to "#B74771",
                "lancet2.inner#g02" to "#B74771",
                "lancet2.inner#g03" to "#B74771",
                "lancet2.inner#g04" to "#B74771",
                "lancet2.inner#g05" to "#B74771",
                "lancet2.inner#g06" to "#B74771",
                "lancet2.inner#g07" to "#B74771",
                "lancet2.inner#g08" to "#B74771",
                "lancet2.inner#g09" to "#B74771",
                "lancet2.inner#g10" to "#B74771",
                "lancet2.inner#g11" to "#B74771",
                "lancet2.middle" to "#C66B89",
                "lancet2.middle#g00" to "#C66B89",
                "lancet2.middle#g01" to "#C66B89",
                "lancet2.middle#g02" to "#C66B89",
                "lancet2.middle#g03" to "#C66B89",
                "lancet2.middle#g04" to "#C66B89",
                "lancet2.middle#g05" to "#C66B89",
                "lancet2.middle#g06" to "#C66B89",
                "lancet2.middle#g07" to "#C66B89",
                "lancet2.middle#g08" to "#C66B89",
                "lancet2.middle#g09" to "#C66B89",
                "lancet2.middle#g10" to "#C66B89",
                "lancet2.middle#g11" to "#C66B89",
                "lancet2.head" to "#A62F5F",
                "lancet2.head#g00" to "#A62F5F",
                "lancet2.head#g01" to "#A62F5F",
                "lancet2.head#g02" to "#A62F5F",
                "lancet2.head#g03" to "#A62F5F",
                "lancet2.head#g04" to "#A62F5F",
                "lancet2.head#g05" to "#A62F5F",
                "lancet2.head#g06" to "#A62F5F",
                "lancet2.head#g07" to "#A62F5F",
                "lancet2.head#g08" to "#A62F5F",
                "lancet2.head#g09" to "#A62F5F",
                "lancet2.head#g10" to "#A62F5F",
                "lancet2.head#g11" to "#A62F5F")),
        )
    }

    /** Étape 36 (6 déc. 2026) : l'intérieur de D (étape 35), jugé meilleure
     *  structure (lobes et lunules framboise #AE205B, grands écoinçons sombres
     *  #521539 : les lobes forment une étoile rose autour du cœur), avec trois
     *  couronnes. Lumière couronne 0, cœur et or inchangés.
     *  D1 : grandes lancettes grenat #7B0045 / #6D013D / #600135 (0,38 → 0,32),
     *  bordure #50002B (0,28) : E1 éclaircie d'un cran.
     *  D2 : grandes lancettes verre clair rosé #FCDFE9 / #F8D7E3 / #F4CFDD (0,93 →
     *  0,89), bordure #740D3F : E2 rosée.
     *  D3 : grandes lancettes framboise profond #B62565 / #A91E5C / #9D1754 (0,52 →
     *  0,46, teinte 0°, 88 à 92 % de la saturation maximale), bordure #430A25. */
    val ROSE_ABX_PISTES_36: List<Triple<String, String, RosacePalette>> by lazy {
        val m0 = ROSE_ABX_PISTES_33.first { it.first == "ROSE_A-M0-L1-reference" }.third
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            m0.copy(name = "Rose Laetare — A-$nom (étape 36)", overrides = m0.overrides + mm.mapValues { c(it.value) }))
        listOf(ROSE_ABX_PISTES_35.first { it.first == "ROSE_A-D-coeur-dans-son-ecrin" },
            v("ROSE_A-D1-D-couronne-E1-eclaircie", "D1 intérieur de D, couronne grenat (E1 éclaircie d'un cran)", mapOf(
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel1.outer" to "#521539",
                "spandrel1.outer#g00" to "#521539",
                "spandrel1.outer#g01" to "#521539",
                "spandrel1.outer#g02" to "#521539",
                "spandrel1.outer#g03" to "#521539",
                "spandrel1.outer#g04" to "#521539",
                "spandrel1.outer#g05" to "#521539",
                "spandrel1.outer#g06" to "#521539",
                "spandrel1.outer#g07" to "#521539",
                "spandrel1.outer#g08" to "#521539",
                "spandrel1.outer#g09" to "#521539",
                "spandrel1.outer#g10" to "#521539",
                "spandrel1.outer#g11" to "#521539",
                "spandrel1.outer#g12" to "#521539",
                "spandrel1.outer#g13" to "#521539",
                "spandrel1.outer#g14" to "#521539",
                "spandrel1.outer#g15" to "#521539",
                "spandrel1.outer#g16" to "#521539",
                "spandrel1.outer#g17" to "#521539",
                "spandrel1.outer#g18" to "#521539",
                "spandrel1.outer#g19" to "#521539",
                "spandrel1.outer#g20" to "#521539",
                "spandrel1.outer#g21" to "#521539",
                "spandrel1.outer#g22" to "#521539",
                "spandrel1.outer#g23" to "#521539",
                "lancet2.inner" to "#7B0045",
                "lancet2.inner#g00" to "#7B0045",
                "lancet2.inner#g01" to "#7B0045",
                "lancet2.inner#g02" to "#7B0045",
                "lancet2.inner#g03" to "#7B0045",
                "lancet2.inner#g04" to "#7B0045",
                "lancet2.inner#g05" to "#7B0045",
                "lancet2.inner#g06" to "#7B0045",
                "lancet2.inner#g07" to "#7B0045",
                "lancet2.inner#g08" to "#7B0045",
                "lancet2.inner#g09" to "#7B0045",
                "lancet2.inner#g10" to "#7B0045",
                "lancet2.inner#g11" to "#7B0045",
                "lancet2.middle" to "#6D013D",
                "lancet2.middle#g00" to "#6D013D",
                "lancet2.middle#g01" to "#6D013D",
                "lancet2.middle#g02" to "#6D013D",
                "lancet2.middle#g03" to "#6D013D",
                "lancet2.middle#g04" to "#6D013D",
                "lancet2.middle#g05" to "#6D013D",
                "lancet2.middle#g06" to "#6D013D",
                "lancet2.middle#g07" to "#6D013D",
                "lancet2.middle#g08" to "#6D013D",
                "lancet2.middle#g09" to "#6D013D",
                "lancet2.middle#g10" to "#6D013D",
                "lancet2.middle#g11" to "#6D013D",
                "lancet2.head" to "#600135",
                "lancet2.head#g00" to "#600135",
                "lancet2.head#g01" to "#600135",
                "lancet2.head#g02" to "#600135",
                "lancet2.head#g03" to "#600135",
                "lancet2.head#g04" to "#600135",
                "lancet2.head#g05" to "#600135",
                "lancet2.head#g06" to "#600135",
                "lancet2.head#g07" to "#600135",
                "lancet2.head#g08" to "#600135",
                "lancet2.head#g09" to "#600135",
                "lancet2.head#g10" to "#600135",
                "lancet2.head#g11" to "#600135",
                "spandrel2" to "#50002B",
                "spandrel2#odd" to "#50002B")),
            v("ROSE_A-D2-D-couronne-E2-rosee", "D2 intérieur de D, couronne verre clair rosé (E2 rosée)", mapOf(
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel1.outer" to "#521539",
                "spandrel1.outer#g00" to "#521539",
                "spandrel1.outer#g01" to "#521539",
                "spandrel1.outer#g02" to "#521539",
                "spandrel1.outer#g03" to "#521539",
                "spandrel1.outer#g04" to "#521539",
                "spandrel1.outer#g05" to "#521539",
                "spandrel1.outer#g06" to "#521539",
                "spandrel1.outer#g07" to "#521539",
                "spandrel1.outer#g08" to "#521539",
                "spandrel1.outer#g09" to "#521539",
                "spandrel1.outer#g10" to "#521539",
                "spandrel1.outer#g11" to "#521539",
                "spandrel1.outer#g12" to "#521539",
                "spandrel1.outer#g13" to "#521539",
                "spandrel1.outer#g14" to "#521539",
                "spandrel1.outer#g15" to "#521539",
                "spandrel1.outer#g16" to "#521539",
                "spandrel1.outer#g17" to "#521539",
                "spandrel1.outer#g18" to "#521539",
                "spandrel1.outer#g19" to "#521539",
                "spandrel1.outer#g20" to "#521539",
                "spandrel1.outer#g21" to "#521539",
                "spandrel1.outer#g22" to "#521539",
                "spandrel1.outer#g23" to "#521539",
                "lancet2.inner" to "#FCDFE9",
                "lancet2.inner#g00" to "#FCDFE9",
                "lancet2.inner#g01" to "#FCDFE9",
                "lancet2.inner#g02" to "#FCDFE9",
                "lancet2.inner#g03" to "#FCDFE9",
                "lancet2.inner#g04" to "#FCDFE9",
                "lancet2.inner#g05" to "#FCDFE9",
                "lancet2.inner#g06" to "#FCDFE9",
                "lancet2.inner#g07" to "#FCDFE9",
                "lancet2.inner#g08" to "#FCDFE9",
                "lancet2.inner#g09" to "#FCDFE9",
                "lancet2.inner#g10" to "#FCDFE9",
                "lancet2.inner#g11" to "#FCDFE9",
                "lancet2.middle" to "#F8D7E3",
                "lancet2.middle#g00" to "#F8D7E3",
                "lancet2.middle#g01" to "#F8D7E3",
                "lancet2.middle#g02" to "#F8D7E3",
                "lancet2.middle#g03" to "#F8D7E3",
                "lancet2.middle#g04" to "#F8D7E3",
                "lancet2.middle#g05" to "#F8D7E3",
                "lancet2.middle#g06" to "#F8D7E3",
                "lancet2.middle#g07" to "#F8D7E3",
                "lancet2.middle#g08" to "#F8D7E3",
                "lancet2.middle#g09" to "#F8D7E3",
                "lancet2.middle#g10" to "#F8D7E3",
                "lancet2.middle#g11" to "#F8D7E3",
                "lancet2.head" to "#F4CFDD",
                "lancet2.head#g00" to "#F4CFDD",
                "lancet2.head#g01" to "#F4CFDD",
                "lancet2.head#g02" to "#F4CFDD",
                "lancet2.head#g03" to "#F4CFDD",
                "lancet2.head#g04" to "#F4CFDD",
                "lancet2.head#g05" to "#F4CFDD",
                "lancet2.head#g06" to "#F4CFDD",
                "lancet2.head#g07" to "#F4CFDD",
                "lancet2.head#g08" to "#F4CFDD",
                "lancet2.head#g09" to "#F4CFDD",
                "lancet2.head#g10" to "#F4CFDD",
                "lancet2.head#g11" to "#F4CFDD",
                "spandrel2" to "#740D3F",
                "spandrel2#odd" to "#740D3F")),
            v("ROSE_A-D3-D-lancettes-framboise-profond", "D3 intérieur de D, grandes lancettes framboise profond, bordure sombre", mapOf(
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel1.outer" to "#521539",
                "spandrel1.outer#g00" to "#521539",
                "spandrel1.outer#g01" to "#521539",
                "spandrel1.outer#g02" to "#521539",
                "spandrel1.outer#g03" to "#521539",
                "spandrel1.outer#g04" to "#521539",
                "spandrel1.outer#g05" to "#521539",
                "spandrel1.outer#g06" to "#521539",
                "spandrel1.outer#g07" to "#521539",
                "spandrel1.outer#g08" to "#521539",
                "spandrel1.outer#g09" to "#521539",
                "spandrel1.outer#g10" to "#521539",
                "spandrel1.outer#g11" to "#521539",
                "spandrel1.outer#g12" to "#521539",
                "spandrel1.outer#g13" to "#521539",
                "spandrel1.outer#g14" to "#521539",
                "spandrel1.outer#g15" to "#521539",
                "spandrel1.outer#g16" to "#521539",
                "spandrel1.outer#g17" to "#521539",
                "spandrel1.outer#g18" to "#521539",
                "spandrel1.outer#g19" to "#521539",
                "spandrel1.outer#g20" to "#521539",
                "spandrel1.outer#g21" to "#521539",
                "spandrel1.outer#g22" to "#521539",
                "spandrel1.outer#g23" to "#521539",
                "lancet2.inner" to "#B62565",
                "lancet2.inner#g00" to "#B62565",
                "lancet2.inner#g01" to "#B62565",
                "lancet2.inner#g02" to "#B62565",
                "lancet2.inner#g03" to "#B62565",
                "lancet2.inner#g04" to "#B62565",
                "lancet2.inner#g05" to "#B62565",
                "lancet2.inner#g06" to "#B62565",
                "lancet2.inner#g07" to "#B62565",
                "lancet2.inner#g08" to "#B62565",
                "lancet2.inner#g09" to "#B62565",
                "lancet2.inner#g10" to "#B62565",
                "lancet2.inner#g11" to "#B62565",
                "lancet2.middle" to "#A91E5C",
                "lancet2.middle#g00" to "#A91E5C",
                "lancet2.middle#g01" to "#A91E5C",
                "lancet2.middle#g02" to "#A91E5C",
                "lancet2.middle#g03" to "#A91E5C",
                "lancet2.middle#g04" to "#A91E5C",
                "lancet2.middle#g05" to "#A91E5C",
                "lancet2.middle#g06" to "#A91E5C",
                "lancet2.middle#g07" to "#A91E5C",
                "lancet2.middle#g08" to "#A91E5C",
                "lancet2.middle#g09" to "#A91E5C",
                "lancet2.middle#g10" to "#A91E5C",
                "lancet2.middle#g11" to "#A91E5C",
                "lancet2.head" to "#9D1754",
                "lancet2.head#g00" to "#9D1754",
                "lancet2.head#g01" to "#9D1754",
                "lancet2.head#g02" to "#9D1754",
                "lancet2.head#g03" to "#9D1754",
                "lancet2.head#g04" to "#9D1754",
                "lancet2.head#g05" to "#9D1754",
                "lancet2.head#g06" to "#9D1754",
                "lancet2.head#g07" to "#9D1754",
                "lancet2.head#g08" to "#9D1754",
                "lancet2.head#g09" to "#9D1754",
                "lancet2.head#g10" to "#9D1754",
                "lancet2.head#g11" to "#9D1754",
                "spandrel2" to "#430A25",
                "spandrel2#odd" to "#430A25")),
        )
    }

    /** Étape 37 (6 déc. 2026), demandes de Laetitia :
     *  1) le centre de M0 / F (grands écoinçons entre les lobes en dégradé
     *  vertical, comme les petites lancettes) avec la couronne de D1 (grandes
     *  lancettes #7B0045 / #6D013D / #600135, bordure #50002B) : le sombre violacé de la
     *  couronne évoque la période violette que percent Laetare et Gaudete.
     *  J1 lobes et lunules framboise #AE205B (ceux de D) ; J2 lobes et lunules
     *  #950956 (ceux de M0 / F). D1 et F en référence.
     *  2) ROSE_ABX_ZOOM_37 : F « zoomée », sans grandes lancettes ni bordure
     *  (exportRosaceZoomSeries). */
    val ROSE_ABX_PISTES_37: List<Triple<String, String, RosacePalette>> by lazy {
        val m0 = ROSE_ABX_PISTES_33.first { it.first == "ROSE_A-M0-L1-reference" }.third
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            m0.copy(name = "Rose Laetare — A-$nom (étape 37)", overrides = m0.overrides + mm.mapValues { c(it.value) }))
        listOf(ROSE_ABX_PISTES_36.first { it.first == "ROSE_A-D1-D-couronne-E1-eclaircie" },
            ROSE_ABX_PISTES_35.first { it.first == "ROSE_A-F-lancettes-milieu-lumineux" },
            v("ROSE_A-J1-ecoincons-degrades-couronne-D1-lobes-framboise", "J1 écoinçons en dégradé, couronne D1, lobes #AE205B", mapOf(
                "lancet2.inner" to "#7B0045",
                "lancet2.inner#g00" to "#7B0045",
                "lancet2.inner#g01" to "#7B0045",
                "lancet2.inner#g02" to "#7B0045",
                "lancet2.inner#g03" to "#7B0045",
                "lancet2.inner#g04" to "#7B0045",
                "lancet2.inner#g05" to "#7B0045",
                "lancet2.inner#g06" to "#7B0045",
                "lancet2.inner#g07" to "#7B0045",
                "lancet2.inner#g08" to "#7B0045",
                "lancet2.inner#g09" to "#7B0045",
                "lancet2.inner#g10" to "#7B0045",
                "lancet2.inner#g11" to "#7B0045",
                "lancet2.middle" to "#6D013D",
                "lancet2.middle#g00" to "#6D013D",
                "lancet2.middle#g01" to "#6D013D",
                "lancet2.middle#g02" to "#6D013D",
                "lancet2.middle#g03" to "#6D013D",
                "lancet2.middle#g04" to "#6D013D",
                "lancet2.middle#g05" to "#6D013D",
                "lancet2.middle#g06" to "#6D013D",
                "lancet2.middle#g07" to "#6D013D",
                "lancet2.middle#g08" to "#6D013D",
                "lancet2.middle#g09" to "#6D013D",
                "lancet2.middle#g10" to "#6D013D",
                "lancet2.middle#g11" to "#6D013D",
                "lancet2.head" to "#600135",
                "lancet2.head#g00" to "#600135",
                "lancet2.head#g01" to "#600135",
                "lancet2.head#g02" to "#600135",
                "lancet2.head#g03" to "#600135",
                "lancet2.head#g04" to "#600135",
                "lancet2.head#g05" to "#600135",
                "lancet2.head#g06" to "#600135",
                "lancet2.head#g07" to "#600135",
                "lancet2.head#g08" to "#600135",
                "lancet2.head#g09" to "#600135",
                "lancet2.head#g10" to "#600135",
                "lancet2.head#g11" to "#600135",
                "spandrel2" to "#50002B",
                "spandrel2#odd" to "#50002B",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B")),
            v("ROSE_A-J2-ecoincons-degrades-couronne-D1-lobes-M0", "J2 écoinçons en dégradé, couronne D1, lobes #950956", mapOf(
                "lancet2.inner" to "#7B0045",
                "lancet2.inner#g00" to "#7B0045",
                "lancet2.inner#g01" to "#7B0045",
                "lancet2.inner#g02" to "#7B0045",
                "lancet2.inner#g03" to "#7B0045",
                "lancet2.inner#g04" to "#7B0045",
                "lancet2.inner#g05" to "#7B0045",
                "lancet2.inner#g06" to "#7B0045",
                "lancet2.inner#g07" to "#7B0045",
                "lancet2.inner#g08" to "#7B0045",
                "lancet2.inner#g09" to "#7B0045",
                "lancet2.inner#g10" to "#7B0045",
                "lancet2.inner#g11" to "#7B0045",
                "lancet2.middle" to "#6D013D",
                "lancet2.middle#g00" to "#6D013D",
                "lancet2.middle#g01" to "#6D013D",
                "lancet2.middle#g02" to "#6D013D",
                "lancet2.middle#g03" to "#6D013D",
                "lancet2.middle#g04" to "#6D013D",
                "lancet2.middle#g05" to "#6D013D",
                "lancet2.middle#g06" to "#6D013D",
                "lancet2.middle#g07" to "#6D013D",
                "lancet2.middle#g08" to "#6D013D",
                "lancet2.middle#g09" to "#6D013D",
                "lancet2.middle#g10" to "#6D013D",
                "lancet2.middle#g11" to "#6D013D",
                "lancet2.head" to "#600135",
                "lancet2.head#g00" to "#600135",
                "lancet2.head#g01" to "#600135",
                "lancet2.head#g02" to "#600135",
                "lancet2.head#g03" to "#600135",
                "lancet2.head#g04" to "#600135",
                "lancet2.head#g05" to "#600135",
                "lancet2.head#g06" to "#600135",
                "lancet2.head#g07" to "#600135",
                "lancet2.head#g08" to "#600135",
                "lancet2.head#g09" to "#600135",
                "lancet2.head#g10" to "#600135",
                "lancet2.head#g11" to "#600135",
                "spandrel2" to "#50002B",
                "spandrel2#odd" to "#50002B")))
    }

    /** Étape 37 : la F de l'étape 35 réduite à son intérieur (cœur, petites
     *  lancettes, lobes, écoinçons en dégradé), qui remplit tout le cadre. */
    val ROSE_ABX_ZOOM_37: List<Pair<String, RosacePalette>> by lazy {
        listOf("ROSE_A-Z1-F-zoom-interieur" to ROSE_ABX_PISTES_35.first { it.first == "ROSE_A-F-lancettes-milieu-lumineux" }.third
            .let { it.copy(name = "Rose Laetare — A-Z1 F, intérieur seul en plein cadre (étape 37)") })
    }

    /** Étape 38 (7 déc. 2026), demande de Laetitia : E1 « écrin sombre »
     *  (étape 35 : grandes lancettes #600235 / #54002D / #4B0128, bordure
     *  #3A021E, lobes et lunules #54002D) avec les grands écoinçons entre les
     *  lobes en dégradé vertical (ceux de M0 / F, #F5D4DE en haut → #C33E64 en
     *  bas). E1G : exactement cela. E1G2 (proposition de Claude) : la même
     *  avec lobes et lunules framboise #AE205B (étoile rose, comme J1).
     *  Références : E1 (étape 35) et J1 (étape 37). */
    val ROSE_ABX_PISTES_38: List<Triple<String, String, RosacePalette>> by lazy {
        val m0 = ROSE_ABX_PISTES_33.first { it.first == "ROSE_A-M0-L1-reference" }.third
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            m0.copy(name = "Rose Laetare — A-$nom (étape 38)", overrides = m0.overrides + mm.mapValues { c(it.value) }))
        listOf(ROSE_ABX_PISTES_35.first { it.first == "ROSE_A-E1-ecrin-sombre" },
            ROSE_ABX_PISTES_37.first { it.first == "ROSE_A-J1-ecoincons-degrades-couronne-D1-lobes-framboise" },
            v("ROSE_A-E1G-ecrin-sombre-ecoincons-degrades", "E1G écrin sombre, écoinçons en dégradé", mapOf(
                "lancet2.inner" to "#600235",
                "lancet2.inner#g00" to "#600235",
                "lancet2.inner#g01" to "#600235",
                "lancet2.inner#g02" to "#600235",
                "lancet2.inner#g03" to "#600235",
                "lancet2.inner#g04" to "#600235",
                "lancet2.inner#g05" to "#600235",
                "lancet2.inner#g06" to "#600235",
                "lancet2.inner#g07" to "#600235",
                "lancet2.inner#g08" to "#600235",
                "lancet2.inner#g09" to "#600235",
                "lancet2.inner#g10" to "#600235",
                "lancet2.inner#g11" to "#600235",
                "lancet2.middle" to "#54002D",
                "lancet2.middle#g00" to "#54002D",
                "lancet2.middle#g01" to "#54002D",
                "lancet2.middle#g02" to "#54002D",
                "lancet2.middle#g03" to "#54002D",
                "lancet2.middle#g04" to "#54002D",
                "lancet2.middle#g05" to "#54002D",
                "lancet2.middle#g06" to "#54002D",
                "lancet2.middle#g07" to "#54002D",
                "lancet2.middle#g08" to "#54002D",
                "lancet2.middle#g09" to "#54002D",
                "lancet2.middle#g10" to "#54002D",
                "lancet2.middle#g11" to "#54002D",
                "lancet2.head" to "#4B0128",
                "lancet2.head#g00" to "#4B0128",
                "lancet2.head#g01" to "#4B0128",
                "lancet2.head#g02" to "#4B0128",
                "lancet2.head#g03" to "#4B0128",
                "lancet2.head#g04" to "#4B0128",
                "lancet2.head#g05" to "#4B0128",
                "lancet2.head#g06" to "#4B0128",
                "lancet2.head#g07" to "#4B0128",
                "lancet2.head#g08" to "#4B0128",
                "lancet2.head#g09" to "#4B0128",
                "lancet2.head#g10" to "#4B0128",
                "lancet2.head#g11" to "#4B0128",
                "arch_spandrel" to "#54002D",
                "head_lune" to "#54002D",
                "spandrel2" to "#3A021E",
                "spandrel2#odd" to "#3A021E")),
            v("ROSE_A-E1G2-ecrin-sombre-ecoincons-degrades-lobes-framboise", "E1G2 écrin sombre, écoinçons en dégradé, lobes #AE205B", mapOf(
                "lancet2.inner" to "#600235",
                "lancet2.inner#g00" to "#600235",
                "lancet2.inner#g01" to "#600235",
                "lancet2.inner#g02" to "#600235",
                "lancet2.inner#g03" to "#600235",
                "lancet2.inner#g04" to "#600235",
                "lancet2.inner#g05" to "#600235",
                "lancet2.inner#g06" to "#600235",
                "lancet2.inner#g07" to "#600235",
                "lancet2.inner#g08" to "#600235",
                "lancet2.inner#g09" to "#600235",
                "lancet2.inner#g10" to "#600235",
                "lancet2.inner#g11" to "#600235",
                "lancet2.middle" to "#54002D",
                "lancet2.middle#g00" to "#54002D",
                "lancet2.middle#g01" to "#54002D",
                "lancet2.middle#g02" to "#54002D",
                "lancet2.middle#g03" to "#54002D",
                "lancet2.middle#g04" to "#54002D",
                "lancet2.middle#g05" to "#54002D",
                "lancet2.middle#g06" to "#54002D",
                "lancet2.middle#g07" to "#54002D",
                "lancet2.middle#g08" to "#54002D",
                "lancet2.middle#g09" to "#54002D",
                "lancet2.middle#g10" to "#54002D",
                "lancet2.middle#g11" to "#54002D",
                "lancet2.head" to "#4B0128",
                "lancet2.head#g00" to "#4B0128",
                "lancet2.head#g01" to "#4B0128",
                "lancet2.head#g02" to "#4B0128",
                "lancet2.head#g03" to "#4B0128",
                "lancet2.head#g04" to "#4B0128",
                "lancet2.head#g05" to "#4B0128",
                "lancet2.head#g06" to "#4B0128",
                "lancet2.head#g07" to "#4B0128",
                "lancet2.head#g08" to "#4B0128",
                "lancet2.head#g09" to "#4B0128",
                "lancet2.head#g10" to "#4B0128",
                "lancet2.head#g11" to "#4B0128",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel2" to "#3A021E",
                "spandrel2#odd" to "#3A021E")))
    }

    /** Étape 39 (7 déc. 2026), brief de l'autre IA « l'écrin que mérite le
     *  cœur ». Base E1G2 (étape 38) : cœur, petites lancettes, écoinçons en
     *  dégradé vertical, or, pierre et lumière (couronne 0) inchangés ; seules
     *  changent les grandes lancettes, les lobes et lunules, la bordure (et,
     *  pour EC4 et EC6, les grands écoinçons).
     *  EC1 piste A, rose joaillier (teinte 352°) : lancettes #C0628E / #B34F80 / #A63C72
     *  (0,62 → 0,52) ; lobes #AE205B ; bordure #740D3F / #810C4A en alternance.
     *  EC2 piste B, rose et rubis (teinte 4°, 92 % de la saturation maximale) :
     *  lancettes #B11B57 / #9E174D / #8B1343 (0,50 → 0,42) ; lobes rubis profond #7A0F37 ;
     *  bordure #740D3F.
     *  EC3 piste C, prune délicat (teinte 345°) : lancettes #B2548D / #A54881 / #983C75 (0,58 →
     *  0,50) ; lobes prune violacé #72235D ; bordure #740D3F.
     *  EC4 piste D, opalin et profond : grands écoinçons opalins unis #F6DDE6
     *  (au lieu du dégradé), lancettes #9B1A54 / #8B0D4D / #7B0045 ; lobes #AE205B ; bordure #600135.
     *  EC5 redistribution des couleurs de J1 / E1G2 : la framboise des lobes
     *  passe aux grandes lancettes (#AE205B / #991452 / #7B0045), le grenat aux lobes (#600135) ;
     *  bordure #50002B.
     *  EC6 (Claude) couronne en transition : lancettes #9B1A54 / #7B0045 / #600135 (0,46 → 0,32,
     *  du framboise profond au grenat, pour adoucir la frontière disque /
     *  couronne) ; lobes #AE205B ; bordure #50002B ; deux crans du haut des
     *  écoinçons un cran plus soutenus (#F2C7D4, #EEBAC9). Référence : E1G2. */
    val ROSE_ABX_PISTES_39: List<Triple<String, String, RosacePalette>> by lazy {
        val e1g2 = ROSE_ABX_PISTES_38.first { it.first == "ROSE_A-E1G2-ecrin-sombre-ecoincons-degrades-lobes-framboise" }
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            e1g2.third.copy(name = "Rose Laetare — A-$nom (étape 39)", overrides = e1g2.third.overrides + mm.mapValues { c(it.value) }))
        listOf(e1g2,
            v("ROSE_A-EC1-rose-joaillier", "EC1 rose joaillier lumineux (piste A)", mapOf(
                "lancet2.inner" to "#C0628E",
                "lancet2.inner#g00" to "#C0628E",
                "lancet2.inner#g01" to "#C0628E",
                "lancet2.inner#g02" to "#C0628E",
                "lancet2.inner#g03" to "#C0628E",
                "lancet2.inner#g04" to "#C0628E",
                "lancet2.inner#g05" to "#C0628E",
                "lancet2.inner#g06" to "#C0628E",
                "lancet2.inner#g07" to "#C0628E",
                "lancet2.inner#g08" to "#C0628E",
                "lancet2.inner#g09" to "#C0628E",
                "lancet2.inner#g10" to "#C0628E",
                "lancet2.inner#g11" to "#C0628E",
                "lancet2.middle" to "#B34F80",
                "lancet2.middle#g00" to "#B34F80",
                "lancet2.middle#g01" to "#B34F80",
                "lancet2.middle#g02" to "#B34F80",
                "lancet2.middle#g03" to "#B34F80",
                "lancet2.middle#g04" to "#B34F80",
                "lancet2.middle#g05" to "#B34F80",
                "lancet2.middle#g06" to "#B34F80",
                "lancet2.middle#g07" to "#B34F80",
                "lancet2.middle#g08" to "#B34F80",
                "lancet2.middle#g09" to "#B34F80",
                "lancet2.middle#g10" to "#B34F80",
                "lancet2.middle#g11" to "#B34F80",
                "lancet2.head" to "#A63C72",
                "lancet2.head#g00" to "#A63C72",
                "lancet2.head#g01" to "#A63C72",
                "lancet2.head#g02" to "#A63C72",
                "lancet2.head#g03" to "#A63C72",
                "lancet2.head#g04" to "#A63C72",
                "lancet2.head#g05" to "#A63C72",
                "lancet2.head#g06" to "#A63C72",
                "lancet2.head#g07" to "#A63C72",
                "lancet2.head#g08" to "#A63C72",
                "lancet2.head#g09" to "#A63C72",
                "lancet2.head#g10" to "#A63C72",
                "lancet2.head#g11" to "#A63C72",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel2" to "#740D3F",
                "spandrel2#odd" to "#810C4A")),
            v("ROSE_A-EC2-rose-et-rubis", "EC2 rose et rubis (piste B)", mapOf(
                "lancet2.inner" to "#B11B57",
                "lancet2.inner#g00" to "#B11B57",
                "lancet2.inner#g01" to "#B11B57",
                "lancet2.inner#g02" to "#B11B57",
                "lancet2.inner#g03" to "#B11B57",
                "lancet2.inner#g04" to "#B11B57",
                "lancet2.inner#g05" to "#B11B57",
                "lancet2.inner#g06" to "#B11B57",
                "lancet2.inner#g07" to "#B11B57",
                "lancet2.inner#g08" to "#B11B57",
                "lancet2.inner#g09" to "#B11B57",
                "lancet2.inner#g10" to "#B11B57",
                "lancet2.inner#g11" to "#B11B57",
                "lancet2.middle" to "#9E174D",
                "lancet2.middle#g00" to "#9E174D",
                "lancet2.middle#g01" to "#9E174D",
                "lancet2.middle#g02" to "#9E174D",
                "lancet2.middle#g03" to "#9E174D",
                "lancet2.middle#g04" to "#9E174D",
                "lancet2.middle#g05" to "#9E174D",
                "lancet2.middle#g06" to "#9E174D",
                "lancet2.middle#g07" to "#9E174D",
                "lancet2.middle#g08" to "#9E174D",
                "lancet2.middle#g09" to "#9E174D",
                "lancet2.middle#g10" to "#9E174D",
                "lancet2.middle#g11" to "#9E174D",
                "lancet2.head" to "#8B1343",
                "lancet2.head#g00" to "#8B1343",
                "lancet2.head#g01" to "#8B1343",
                "lancet2.head#g02" to "#8B1343",
                "lancet2.head#g03" to "#8B1343",
                "lancet2.head#g04" to "#8B1343",
                "lancet2.head#g05" to "#8B1343",
                "lancet2.head#g06" to "#8B1343",
                "lancet2.head#g07" to "#8B1343",
                "lancet2.head#g08" to "#8B1343",
                "lancet2.head#g09" to "#8B1343",
                "lancet2.head#g10" to "#8B1343",
                "lancet2.head#g11" to "#8B1343",
                "arch_spandrel" to "#7A0F37",
                "head_lune" to "#7A0F37",
                "spandrel2" to "#740D3F",
                "spandrel2#odd" to "#740D3F")),
            v("ROSE_A-EC3-prune-delicat", "EC3 rose et prune délicat (piste C)", mapOf(
                "lancet2.inner" to "#B2548D",
                "lancet2.inner#g00" to "#B2548D",
                "lancet2.inner#g01" to "#B2548D",
                "lancet2.inner#g02" to "#B2548D",
                "lancet2.inner#g03" to "#B2548D",
                "lancet2.inner#g04" to "#B2548D",
                "lancet2.inner#g05" to "#B2548D",
                "lancet2.inner#g06" to "#B2548D",
                "lancet2.inner#g07" to "#B2548D",
                "lancet2.inner#g08" to "#B2548D",
                "lancet2.inner#g09" to "#B2548D",
                "lancet2.inner#g10" to "#B2548D",
                "lancet2.inner#g11" to "#B2548D",
                "lancet2.middle" to "#A54881",
                "lancet2.middle#g00" to "#A54881",
                "lancet2.middle#g01" to "#A54881",
                "lancet2.middle#g02" to "#A54881",
                "lancet2.middle#g03" to "#A54881",
                "lancet2.middle#g04" to "#A54881",
                "lancet2.middle#g05" to "#A54881",
                "lancet2.middle#g06" to "#A54881",
                "lancet2.middle#g07" to "#A54881",
                "lancet2.middle#g08" to "#A54881",
                "lancet2.middle#g09" to "#A54881",
                "lancet2.middle#g10" to "#A54881",
                "lancet2.middle#g11" to "#A54881",
                "lancet2.head" to "#983C75",
                "lancet2.head#g00" to "#983C75",
                "lancet2.head#g01" to "#983C75",
                "lancet2.head#g02" to "#983C75",
                "lancet2.head#g03" to "#983C75",
                "lancet2.head#g04" to "#983C75",
                "lancet2.head#g05" to "#983C75",
                "lancet2.head#g06" to "#983C75",
                "lancet2.head#g07" to "#983C75",
                "lancet2.head#g08" to "#983C75",
                "lancet2.head#g09" to "#983C75",
                "lancet2.head#g10" to "#983C75",
                "lancet2.head#g11" to "#983C75",
                "arch_spandrel" to "#72235D",
                "head_lune" to "#72235D",
                "spandrel2" to "#740D3F",
                "spandrel2#odd" to "#740D3F")),
            v("ROSE_A-EC4-opalin-et-profond", "EC4 écoinçons opalins et rose profond (piste D)", mapOf(
                "lancet2.inner" to "#9B1A54",
                "lancet2.inner#g00" to "#9B1A54",
                "lancet2.inner#g01" to "#9B1A54",
                "lancet2.inner#g02" to "#9B1A54",
                "lancet2.inner#g03" to "#9B1A54",
                "lancet2.inner#g04" to "#9B1A54",
                "lancet2.inner#g05" to "#9B1A54",
                "lancet2.inner#g06" to "#9B1A54",
                "lancet2.inner#g07" to "#9B1A54",
                "lancet2.inner#g08" to "#9B1A54",
                "lancet2.inner#g09" to "#9B1A54",
                "lancet2.inner#g10" to "#9B1A54",
                "lancet2.inner#g11" to "#9B1A54",
                "lancet2.middle" to "#8B0D4D",
                "lancet2.middle#g00" to "#8B0D4D",
                "lancet2.middle#g01" to "#8B0D4D",
                "lancet2.middle#g02" to "#8B0D4D",
                "lancet2.middle#g03" to "#8B0D4D",
                "lancet2.middle#g04" to "#8B0D4D",
                "lancet2.middle#g05" to "#8B0D4D",
                "lancet2.middle#g06" to "#8B0D4D",
                "lancet2.middle#g07" to "#8B0D4D",
                "lancet2.middle#g08" to "#8B0D4D",
                "lancet2.middle#g09" to "#8B0D4D",
                "lancet2.middle#g10" to "#8B0D4D",
                "lancet2.middle#g11" to "#8B0D4D",
                "lancet2.head" to "#7B0045",
                "lancet2.head#g00" to "#7B0045",
                "lancet2.head#g01" to "#7B0045",
                "lancet2.head#g02" to "#7B0045",
                "lancet2.head#g03" to "#7B0045",
                "lancet2.head#g04" to "#7B0045",
                "lancet2.head#g05" to "#7B0045",
                "lancet2.head#g06" to "#7B0045",
                "lancet2.head#g07" to "#7B0045",
                "lancet2.head#g08" to "#7B0045",
                "lancet2.head#g09" to "#7B0045",
                "lancet2.head#g10" to "#7B0045",
                "lancet2.head#g11" to "#7B0045",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel2" to "#600135",
                "spandrel2#odd" to "#600135",
                "spandrel1.outer" to "#F6DDE6",
                "spandrel1.outer#g00" to "#F6DDE6",
                "spandrel1.outer#g01" to "#F6DDE6",
                "spandrel1.outer#g02" to "#F6DDE6",
                "spandrel1.outer#g03" to "#F6DDE6",
                "spandrel1.outer#g04" to "#F6DDE6",
                "spandrel1.outer#g05" to "#F6DDE6",
                "spandrel1.outer#g06" to "#F6DDE6",
                "spandrel1.outer#g07" to "#F6DDE6",
                "spandrel1.outer#g08" to "#F6DDE6",
                "spandrel1.outer#g09" to "#F6DDE6",
                "spandrel1.outer#g10" to "#F6DDE6",
                "spandrel1.outer#g11" to "#F6DDE6")),
            v("ROSE_A-EC5-redistribution", "EC5 palette de J1 / E1G2 redistribuée", mapOf(
                "lancet2.inner" to "#AE205B",
                "lancet2.inner#g00" to "#AE205B",
                "lancet2.inner#g01" to "#AE205B",
                "lancet2.inner#g02" to "#AE205B",
                "lancet2.inner#g03" to "#AE205B",
                "lancet2.inner#g04" to "#AE205B",
                "lancet2.inner#g05" to "#AE205B",
                "lancet2.inner#g06" to "#AE205B",
                "lancet2.inner#g07" to "#AE205B",
                "lancet2.inner#g08" to "#AE205B",
                "lancet2.inner#g09" to "#AE205B",
                "lancet2.inner#g10" to "#AE205B",
                "lancet2.inner#g11" to "#AE205B",
                "lancet2.middle" to "#991452",
                "lancet2.middle#g00" to "#991452",
                "lancet2.middle#g01" to "#991452",
                "lancet2.middle#g02" to "#991452",
                "lancet2.middle#g03" to "#991452",
                "lancet2.middle#g04" to "#991452",
                "lancet2.middle#g05" to "#991452",
                "lancet2.middle#g06" to "#991452",
                "lancet2.middle#g07" to "#991452",
                "lancet2.middle#g08" to "#991452",
                "lancet2.middle#g09" to "#991452",
                "lancet2.middle#g10" to "#991452",
                "lancet2.middle#g11" to "#991452",
                "lancet2.head" to "#7B0045",
                "lancet2.head#g00" to "#7B0045",
                "lancet2.head#g01" to "#7B0045",
                "lancet2.head#g02" to "#7B0045",
                "lancet2.head#g03" to "#7B0045",
                "lancet2.head#g04" to "#7B0045",
                "lancet2.head#g05" to "#7B0045",
                "lancet2.head#g06" to "#7B0045",
                "lancet2.head#g07" to "#7B0045",
                "lancet2.head#g08" to "#7B0045",
                "lancet2.head#g09" to "#7B0045",
                "lancet2.head#g10" to "#7B0045",
                "lancet2.head#g11" to "#7B0045",
                "arch_spandrel" to "#600135",
                "head_lune" to "#600135",
                "spandrel2" to "#50002B",
                "spandrel2#odd" to "#50002B")),
            v("ROSE_A-EC6-couronne-en-transition", "EC6 couronne en transition (proposition de Claude)", mapOf(
                "lancet2.inner" to "#9B1A54",
                "lancet2.inner#g00" to "#9B1A54",
                "lancet2.inner#g01" to "#9B1A54",
                "lancet2.inner#g02" to "#9B1A54",
                "lancet2.inner#g03" to "#9B1A54",
                "lancet2.inner#g04" to "#9B1A54",
                "lancet2.inner#g05" to "#9B1A54",
                "lancet2.inner#g06" to "#9B1A54",
                "lancet2.inner#g07" to "#9B1A54",
                "lancet2.inner#g08" to "#9B1A54",
                "lancet2.inner#g09" to "#9B1A54",
                "lancet2.inner#g10" to "#9B1A54",
                "lancet2.inner#g11" to "#9B1A54",
                "lancet2.middle" to "#7B0045",
                "lancet2.middle#g00" to "#7B0045",
                "lancet2.middle#g01" to "#7B0045",
                "lancet2.middle#g02" to "#7B0045",
                "lancet2.middle#g03" to "#7B0045",
                "lancet2.middle#g04" to "#7B0045",
                "lancet2.middle#g05" to "#7B0045",
                "lancet2.middle#g06" to "#7B0045",
                "lancet2.middle#g07" to "#7B0045",
                "lancet2.middle#g08" to "#7B0045",
                "lancet2.middle#g09" to "#7B0045",
                "lancet2.middle#g10" to "#7B0045",
                "lancet2.middle#g11" to "#7B0045",
                "lancet2.head" to "#600135",
                "lancet2.head#g00" to "#600135",
                "lancet2.head#g01" to "#600135",
                "lancet2.head#g02" to "#600135",
                "lancet2.head#g03" to "#600135",
                "lancet2.head#g04" to "#600135",
                "lancet2.head#g05" to "#600135",
                "lancet2.head#g06" to "#600135",
                "lancet2.head#g07" to "#600135",
                "lancet2.head#g08" to "#600135",
                "lancet2.head#g09" to "#600135",
                "lancet2.head#g10" to "#600135",
                "lancet2.head#g11" to "#600135",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel2" to "#50002B",
                "spandrel2#odd" to "#50002B",
                "spandrel1.outer#g00" to "#F2C7D4",
                "spandrel1.outer#g01" to "#EEBAC9")),
        )
    }

    /** Étape 40 (7 déc. 2026), brief de l'autre IA « le rose qui perce le
     *  violet » : rose dominant, profondeur suggérée par la prune et
     *  l'aubergine (teintes 335 à 350°), pas de violet franc. Base E1G2
     *  (étape 38) : cœur, petites lancettes, écoinçons en dégradé, or, pierre,
     *  lumière (couronne 0) inchangés ; changent les grandes lancettes
     *  (pied / milieu / tête), les lobes et lunules, la bordure.
     *  LA1 piste A : lancettes #DA668B / #CE5882 / #A14174 (rose lumineux, tête prune), lobes
     *  #AE205B, bordure aubergine #4C1043.
     *  LA2 piste B : lancettes framboise froid #B7366E / #A53063 / #932A58, lobes aubergine
     *  #5B1750, bordure aubergine #410C39.
     *  LA3 piste C : lancettes #D28DA7 / #C5658D / #A34B7C (poudré → framboise → prune), lobes
     *  #AE205B, bordure prune #581745.
     *  LA4 piste D : lancettes rose épanoui #CC5A82 / #C34E79 / #BB4271, lobes #AE205B, bordure
     *  aubergine en deux nuances #521648 / #440F3C.
     *  LA5 (Claude) : la structure de E1G2 / J1 (couronne sombre), dans une
     *  couronne prune-aubergine #85165C / #731152 / #620D48, bordure #410C39, lobes #AE205B.
     *  Référence : E1G2. */
    val ROSE_ABX_PISTES_40: List<Triple<String, String, RosacePalette>> by lazy {
        val e1g2 = ROSE_ABX_PISTES_38.first { it.first == "ROSE_A-E1G2-ecrin-sombre-ecoincons-degrades-lobes-framboise" }
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            e1g2.third.copy(name = "Rose Laetare — A-$nom (étape 40)", overrides = e1g2.third.overrides + mm.mapValues { c(it.value) }))
        listOf(e1g2,
            v("ROSE_A-LA1-rose-lumineux-ecrin-prune", "LA1 rose lumineux et écrin prune (piste A)", mapOf(
                "lancet2.inner" to "#DA668B",
                "lancet2.inner#g00" to "#DA668B",
                "lancet2.inner#g01" to "#DA668B",
                "lancet2.inner#g02" to "#DA668B",
                "lancet2.inner#g03" to "#DA668B",
                "lancet2.inner#g04" to "#DA668B",
                "lancet2.inner#g05" to "#DA668B",
                "lancet2.inner#g06" to "#DA668B",
                "lancet2.inner#g07" to "#DA668B",
                "lancet2.inner#g08" to "#DA668B",
                "lancet2.inner#g09" to "#DA668B",
                "lancet2.inner#g10" to "#DA668B",
                "lancet2.inner#g11" to "#DA668B",
                "lancet2.middle" to "#CE5882",
                "lancet2.middle#g00" to "#CE5882",
                "lancet2.middle#g01" to "#CE5882",
                "lancet2.middle#g02" to "#CE5882",
                "lancet2.middle#g03" to "#CE5882",
                "lancet2.middle#g04" to "#CE5882",
                "lancet2.middle#g05" to "#CE5882",
                "lancet2.middle#g06" to "#CE5882",
                "lancet2.middle#g07" to "#CE5882",
                "lancet2.middle#g08" to "#CE5882",
                "lancet2.middle#g09" to "#CE5882",
                "lancet2.middle#g10" to "#CE5882",
                "lancet2.middle#g11" to "#CE5882",
                "lancet2.head" to "#A14174",
                "lancet2.head#g00" to "#A14174",
                "lancet2.head#g01" to "#A14174",
                "lancet2.head#g02" to "#A14174",
                "lancet2.head#g03" to "#A14174",
                "lancet2.head#g04" to "#A14174",
                "lancet2.head#g05" to "#A14174",
                "lancet2.head#g06" to "#A14174",
                "lancet2.head#g07" to "#A14174",
                "lancet2.head#g08" to "#A14174",
                "lancet2.head#g09" to "#A14174",
                "lancet2.head#g10" to "#A14174",
                "lancet2.head#g11" to "#A14174",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel2" to "#4C1043",
                "spandrel2#odd" to "#4C1043")),
            v("ROSE_A-LA2-framboise-aubergine", "LA2 framboise et aubergine veloutée (piste B)", mapOf(
                "lancet2.inner" to "#B7366E",
                "lancet2.inner#g00" to "#B7366E",
                "lancet2.inner#g01" to "#B7366E",
                "lancet2.inner#g02" to "#B7366E",
                "lancet2.inner#g03" to "#B7366E",
                "lancet2.inner#g04" to "#B7366E",
                "lancet2.inner#g05" to "#B7366E",
                "lancet2.inner#g06" to "#B7366E",
                "lancet2.inner#g07" to "#B7366E",
                "lancet2.inner#g08" to "#B7366E",
                "lancet2.inner#g09" to "#B7366E",
                "lancet2.inner#g10" to "#B7366E",
                "lancet2.inner#g11" to "#B7366E",
                "lancet2.middle" to "#A53063",
                "lancet2.middle#g00" to "#A53063",
                "lancet2.middle#g01" to "#A53063",
                "lancet2.middle#g02" to "#A53063",
                "lancet2.middle#g03" to "#A53063",
                "lancet2.middle#g04" to "#A53063",
                "lancet2.middle#g05" to "#A53063",
                "lancet2.middle#g06" to "#A53063",
                "lancet2.middle#g07" to "#A53063",
                "lancet2.middle#g08" to "#A53063",
                "lancet2.middle#g09" to "#A53063",
                "lancet2.middle#g10" to "#A53063",
                "lancet2.middle#g11" to "#A53063",
                "lancet2.head" to "#932A58",
                "lancet2.head#g00" to "#932A58",
                "lancet2.head#g01" to "#932A58",
                "lancet2.head#g02" to "#932A58",
                "lancet2.head#g03" to "#932A58",
                "lancet2.head#g04" to "#932A58",
                "lancet2.head#g05" to "#932A58",
                "lancet2.head#g06" to "#932A58",
                "lancet2.head#g07" to "#932A58",
                "lancet2.head#g08" to "#932A58",
                "lancet2.head#g09" to "#932A58",
                "lancet2.head#g10" to "#932A58",
                "lancet2.head#g11" to "#932A58",
                "arch_spandrel" to "#5B1750",
                "head_lune" to "#5B1750",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39")),
            v("ROSE_A-LA3-poudre-lumineux-framboise", "LA3 rose poudré lumineux et profondeur framboise (piste C)", mapOf(
                "lancet2.inner" to "#D28DA7",
                "lancet2.inner#g00" to "#D28DA7",
                "lancet2.inner#g01" to "#D28DA7",
                "lancet2.inner#g02" to "#D28DA7",
                "lancet2.inner#g03" to "#D28DA7",
                "lancet2.inner#g04" to "#D28DA7",
                "lancet2.inner#g05" to "#D28DA7",
                "lancet2.inner#g06" to "#D28DA7",
                "lancet2.inner#g07" to "#D28DA7",
                "lancet2.inner#g08" to "#D28DA7",
                "lancet2.inner#g09" to "#D28DA7",
                "lancet2.inner#g10" to "#D28DA7",
                "lancet2.inner#g11" to "#D28DA7",
                "lancet2.middle" to "#C5658D",
                "lancet2.middle#g00" to "#C5658D",
                "lancet2.middle#g01" to "#C5658D",
                "lancet2.middle#g02" to "#C5658D",
                "lancet2.middle#g03" to "#C5658D",
                "lancet2.middle#g04" to "#C5658D",
                "lancet2.middle#g05" to "#C5658D",
                "lancet2.middle#g06" to "#C5658D",
                "lancet2.middle#g07" to "#C5658D",
                "lancet2.middle#g08" to "#C5658D",
                "lancet2.middle#g09" to "#C5658D",
                "lancet2.middle#g10" to "#C5658D",
                "lancet2.middle#g11" to "#C5658D",
                "lancet2.head" to "#A34B7C",
                "lancet2.head#g00" to "#A34B7C",
                "lancet2.head#g01" to "#A34B7C",
                "lancet2.head#g02" to "#A34B7C",
                "lancet2.head#g03" to "#A34B7C",
                "lancet2.head#g04" to "#A34B7C",
                "lancet2.head#g05" to "#A34B7C",
                "lancet2.head#g06" to "#A34B7C",
                "lancet2.head#g07" to "#A34B7C",
                "lancet2.head#g08" to "#A34B7C",
                "lancet2.head#g09" to "#A34B7C",
                "lancet2.head#g10" to "#A34B7C",
                "lancet2.head#g11" to "#A34B7C",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel2" to "#581745",
                "spandrel2#odd" to "#581745")),
            v("ROSE_A-LA4-rayonnante-plusieurs-niveaux", "LA4 composition rayonnante à plusieurs niveaux (piste D)", mapOf(
                "lancet2.inner" to "#CC5A82",
                "lancet2.inner#g00" to "#CC5A82",
                "lancet2.inner#g01" to "#CC5A82",
                "lancet2.inner#g02" to "#CC5A82",
                "lancet2.inner#g03" to "#CC5A82",
                "lancet2.inner#g04" to "#CC5A82",
                "lancet2.inner#g05" to "#CC5A82",
                "lancet2.inner#g06" to "#CC5A82",
                "lancet2.inner#g07" to "#CC5A82",
                "lancet2.inner#g08" to "#CC5A82",
                "lancet2.inner#g09" to "#CC5A82",
                "lancet2.inner#g10" to "#CC5A82",
                "lancet2.inner#g11" to "#CC5A82",
                "lancet2.middle" to "#C34E79",
                "lancet2.middle#g00" to "#C34E79",
                "lancet2.middle#g01" to "#C34E79",
                "lancet2.middle#g02" to "#C34E79",
                "lancet2.middle#g03" to "#C34E79",
                "lancet2.middle#g04" to "#C34E79",
                "lancet2.middle#g05" to "#C34E79",
                "lancet2.middle#g06" to "#C34E79",
                "lancet2.middle#g07" to "#C34E79",
                "lancet2.middle#g08" to "#C34E79",
                "lancet2.middle#g09" to "#C34E79",
                "lancet2.middle#g10" to "#C34E79",
                "lancet2.middle#g11" to "#C34E79",
                "lancet2.head" to "#BB4271",
                "lancet2.head#g00" to "#BB4271",
                "lancet2.head#g01" to "#BB4271",
                "lancet2.head#g02" to "#BB4271",
                "lancet2.head#g03" to "#BB4271",
                "lancet2.head#g04" to "#BB4271",
                "lancet2.head#g05" to "#BB4271",
                "lancet2.head#g06" to "#BB4271",
                "lancet2.head#g07" to "#BB4271",
                "lancet2.head#g08" to "#BB4271",
                "lancet2.head#g09" to "#BB4271",
                "lancet2.head#g10" to "#BB4271",
                "lancet2.head#g11" to "#BB4271",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel2" to "#521648",
                "spandrel2#odd" to "#440F3C")),
            v("ROSE_A-LA5-couronne-prune-aubergine", "LA5 couronne prune et aubergine (proposition de Claude)", mapOf(
                "lancet2.inner" to "#85165C",
                "lancet2.inner#g00" to "#85165C",
                "lancet2.inner#g01" to "#85165C",
                "lancet2.inner#g02" to "#85165C",
                "lancet2.inner#g03" to "#85165C",
                "lancet2.inner#g04" to "#85165C",
                "lancet2.inner#g05" to "#85165C",
                "lancet2.inner#g06" to "#85165C",
                "lancet2.inner#g07" to "#85165C",
                "lancet2.inner#g08" to "#85165C",
                "lancet2.inner#g09" to "#85165C",
                "lancet2.inner#g10" to "#85165C",
                "lancet2.inner#g11" to "#85165C",
                "lancet2.middle" to "#731152",
                "lancet2.middle#g00" to "#731152",
                "lancet2.middle#g01" to "#731152",
                "lancet2.middle#g02" to "#731152",
                "lancet2.middle#g03" to "#731152",
                "lancet2.middle#g04" to "#731152",
                "lancet2.middle#g05" to "#731152",
                "lancet2.middle#g06" to "#731152",
                "lancet2.middle#g07" to "#731152",
                "lancet2.middle#g08" to "#731152",
                "lancet2.middle#g09" to "#731152",
                "lancet2.middle#g10" to "#731152",
                "lancet2.middle#g11" to "#731152",
                "lancet2.head" to "#620D48",
                "lancet2.head#g00" to "#620D48",
                "lancet2.head#g01" to "#620D48",
                "lancet2.head#g02" to "#620D48",
                "lancet2.head#g03" to "#620D48",
                "lancet2.head#g04" to "#620D48",
                "lancet2.head#g05" to "#620D48",
                "lancet2.head#g06" to "#620D48",
                "lancet2.head#g07" to "#620D48",
                "lancet2.head#g08" to "#620D48",
                "lancet2.head#g09" to "#620D48",
                "lancet2.head#g10" to "#620D48",
                "lancet2.head#g11" to "#620D48",
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39")),
        )
    }

    /** Étape 41 (7 déc. 2026) : échelle de clarté des grenats sur la
     *  structure exacte de E1G2 (écoinçons en dégradé, lobes et lunules
     *  framboise #AE205B, lumière de la couronne 0). Seules changent les
     *  grandes lancettes et la bordure (grenats teinte 356°, 98 % de la
     *  saturation maximale). E1G2 : lancettes 0,32 → 0,27, bordure 0,23 ;
     *  J1 : 0,38 → 0,32, bordure 0,28 ;
     *  GR1 : #8C0550 / #7F0448 / #71033F (0,42 → 0,36, bordure 0,30, #570230) ;
     *  GR2 : #9F075B / #910553 / #83044A (0,46 → 0,40, bordure 0,33, #640237) ;
     *  GR3 : #B20967 / #A4075E / #960656 (0,50 → 0,44, bordure 0,36, #71033F). */
    val ROSE_ABX_PISTES_41: List<Triple<String, String, RosacePalette>> by lazy {
        val e1g2 = ROSE_ABX_PISTES_38.first { it.first == "ROSE_A-E1G2-ecrin-sombre-ecoincons-degrades-lobes-framboise" }
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            e1g2.third.copy(name = "Rose Laetare — A-$nom (étape 41)", overrides = e1g2.third.overrides + mm.mapValues { c(it.value) }))
        listOf(e1g2, ROSE_ABX_PISTES_37.first { it.first == "ROSE_A-J1-ecoincons-degrades-couronne-D1-lobes-framboise" },
            v("ROSE_A-GR1-grenat-1", "GR1 E1G2 en grenat plus clair (0,42 → 0,36, bordure 0,30)", mapOf(
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#570230",
                "spandrel2#odd" to "#570230")),
            v("ROSE_A-GR2-grenat-2", "GR2 E1G2 en grenat plus clair (0,46 → 0,40, bordure 0,33)", mapOf(
                "lancet2.inner" to "#9F075B",
                "lancet2.inner#g00" to "#9F075B",
                "lancet2.inner#g01" to "#9F075B",
                "lancet2.inner#g02" to "#9F075B",
                "lancet2.inner#g03" to "#9F075B",
                "lancet2.inner#g04" to "#9F075B",
                "lancet2.inner#g05" to "#9F075B",
                "lancet2.inner#g06" to "#9F075B",
                "lancet2.inner#g07" to "#9F075B",
                "lancet2.inner#g08" to "#9F075B",
                "lancet2.inner#g09" to "#9F075B",
                "lancet2.inner#g10" to "#9F075B",
                "lancet2.inner#g11" to "#9F075B",
                "lancet2.middle" to "#910553",
                "lancet2.middle#g00" to "#910553",
                "lancet2.middle#g01" to "#910553",
                "lancet2.middle#g02" to "#910553",
                "lancet2.middle#g03" to "#910553",
                "lancet2.middle#g04" to "#910553",
                "lancet2.middle#g05" to "#910553",
                "lancet2.middle#g06" to "#910553",
                "lancet2.middle#g07" to "#910553",
                "lancet2.middle#g08" to "#910553",
                "lancet2.middle#g09" to "#910553",
                "lancet2.middle#g10" to "#910553",
                "lancet2.middle#g11" to "#910553",
                "lancet2.head" to "#83044A",
                "lancet2.head#g00" to "#83044A",
                "lancet2.head#g01" to "#83044A",
                "lancet2.head#g02" to "#83044A",
                "lancet2.head#g03" to "#83044A",
                "lancet2.head#g04" to "#83044A",
                "lancet2.head#g05" to "#83044A",
                "lancet2.head#g06" to "#83044A",
                "lancet2.head#g07" to "#83044A",
                "lancet2.head#g08" to "#83044A",
                "lancet2.head#g09" to "#83044A",
                "lancet2.head#g10" to "#83044A",
                "lancet2.head#g11" to "#83044A",
                "spandrel2" to "#640237",
                "spandrel2#odd" to "#640237")),
            v("ROSE_A-GR3-grenat-3", "GR3 E1G2 en grenat plus clair (0,50 → 0,44, bordure 0,36)", mapOf(
                "lancet2.inner" to "#B20967",
                "lancet2.inner#g00" to "#B20967",
                "lancet2.inner#g01" to "#B20967",
                "lancet2.inner#g02" to "#B20967",
                "lancet2.inner#g03" to "#B20967",
                "lancet2.inner#g04" to "#B20967",
                "lancet2.inner#g05" to "#B20967",
                "lancet2.inner#g06" to "#B20967",
                "lancet2.inner#g07" to "#B20967",
                "lancet2.inner#g08" to "#B20967",
                "lancet2.inner#g09" to "#B20967",
                "lancet2.inner#g10" to "#B20967",
                "lancet2.inner#g11" to "#B20967",
                "lancet2.middle" to "#A4075E",
                "lancet2.middle#g00" to "#A4075E",
                "lancet2.middle#g01" to "#A4075E",
                "lancet2.middle#g02" to "#A4075E",
                "lancet2.middle#g03" to "#A4075E",
                "lancet2.middle#g04" to "#A4075E",
                "lancet2.middle#g05" to "#A4075E",
                "lancet2.middle#g06" to "#A4075E",
                "lancet2.middle#g07" to "#A4075E",
                "lancet2.middle#g08" to "#A4075E",
                "lancet2.middle#g09" to "#A4075E",
                "lancet2.middle#g10" to "#A4075E",
                "lancet2.middle#g11" to "#A4075E",
                "lancet2.head" to "#960656",
                "lancet2.head#g00" to "#960656",
                "lancet2.head#g01" to "#960656",
                "lancet2.head#g02" to "#960656",
                "lancet2.head#g03" to "#960656",
                "lancet2.head#g04" to "#960656",
                "lancet2.head#g05" to "#960656",
                "lancet2.head#g06" to "#960656",
                "lancet2.head#g07" to "#960656",
                "lancet2.head#g08" to "#960656",
                "lancet2.head#g09" to "#960656",
                "lancet2.head#g10" to "#960656",
                "lancet2.head#g11" to "#960656",
                "spandrel2" to "#71033F",
                "spandrel2#odd" to "#71033F")),
        )
    }

    /** Étape 42 (7 déc. 2026), brief de reprise de l'autre IA (séries A, B, C ;
     *  la série D de synthèses viendra après). Base : LA5 (étape 40 :
     *  structure E1G2, grandes lancettes prune-aubergine #85165C / #731152 /
     *  #620D48, bordure #410C39, lobes et lunules #AE205B). Une seule zone
     *  change par version. Codes préfixés « 42 » (A1 = LA5, A3 = B1 = GR1,
     *  A4 = B3 = J1, A5 = LA2 : rendus existants, non réexportés).
     *  Série A (grandes lancettes et bordure) : A2 LA5 adoucie (#893365 /
     *  #7A2A5B / #6B2152, bordure #4C1B40) ; A6 LA3 sans vieux rose (#D6749B
     *  / #C1558A / #A3447A, bordure #581745) ; A7 LA4 avec un dégradé vertical
     *  discret (haut #D9668E / #D15B85 / #C94F7C, bas #BA4374 / #B0376F /
     *  #A52D6A, bordure #521648 / #440F3C) ; A8 rose au pied, prune à la tête
     *  (#CC5A82 / #9B3B6E / #721552, bordure #410C39).
     *  Série B : B2 grenat intermédiaire (#83044A / #760342 / #68023A, bordure
     *  #53012D), entre GR1 et J1.
     *  Série C (lobes arch_spandrel ; lunules #AE205B fixes, qui sertissent
     *  l'or ; qualificatifs par lobe entier, voir lobeOverride) : C1 rose
     *  lumineux #E48DA8 ; C2 framboise #AE205B ; C3 dégradé vertical
     *  #C94F7C (haut) → #6F285C (bas) ; C4 #CC5A82 et #B73F6E alternés ;
     *  C5 #E48DA8, croix framboise #AE205B (lobes de 12 h, 3 h, 6 h, 9 h) ;
     *  C6 #AE205B et #CC5A82 alternés ; C7 dégradé vertical #E696AE →
     *  #9D4576. *
     *  Croisements de l'autre IA (ajoutés le 7 déc. ; lobes et lunules #AE205B
     *  de la base) : X1 lancettes de LA2 (#B7366E / #A53063 / #932A58) et
     *  bordure de GR2 (#640237) ; X2 lancettes de LA4 (#CC5A82 / #C34E79 /
     *  #BB4271) et bordure #640237 ; X3 famille de LA2 en dégradé vertical
     *  discret (haut #D34080 / #C03974 / #AE3368, bas #A53063 / #932A58 /
     *  #82244D), bordure #410C39 ; X4 LA2 un cran plus claire (#C93C7A /
     *  #B7366E / #A53063), bordure aubergine adoucie #4A1B42. */
    val ROSE_ABX_PISTES_42: List<Triple<String, String, RosacePalette>> by lazy {
        val la5 = ROSE_ABX_PISTES_40.first { it.first == "ROSE_A-LA5-couronne-prune-aubergine" }
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            la5.third.copy(name = "Rose Laetare — A-$nom (étape 42)", overrides = la5.third.overrides + mm.mapValues { c(it.value) }))
        listOf(la5,
            v("ROSE_A-42A2-prune-aubergine-adoucie", "A2 couronne prune-aubergine adoucie", mapOf(
                "lancet2.inner" to "#893365",
                "lancet2.inner#g00" to "#893365",
                "lancet2.inner#g01" to "#893365",
                "lancet2.inner#g02" to "#893365",
                "lancet2.inner#g03" to "#893365",
                "lancet2.inner#g04" to "#893365",
                "lancet2.inner#g05" to "#893365",
                "lancet2.inner#g06" to "#893365",
                "lancet2.inner#g07" to "#893365",
                "lancet2.inner#g08" to "#893365",
                "lancet2.inner#g09" to "#893365",
                "lancet2.inner#g10" to "#893365",
                "lancet2.inner#g11" to "#893365",
                "lancet2.middle" to "#7A2A5B",
                "lancet2.middle#g00" to "#7A2A5B",
                "lancet2.middle#g01" to "#7A2A5B",
                "lancet2.middle#g02" to "#7A2A5B",
                "lancet2.middle#g03" to "#7A2A5B",
                "lancet2.middle#g04" to "#7A2A5B",
                "lancet2.middle#g05" to "#7A2A5B",
                "lancet2.middle#g06" to "#7A2A5B",
                "lancet2.middle#g07" to "#7A2A5B",
                "lancet2.middle#g08" to "#7A2A5B",
                "lancet2.middle#g09" to "#7A2A5B",
                "lancet2.middle#g10" to "#7A2A5B",
                "lancet2.middle#g11" to "#7A2A5B",
                "lancet2.head" to "#6B2152",
                "lancet2.head#g00" to "#6B2152",
                "lancet2.head#g01" to "#6B2152",
                "lancet2.head#g02" to "#6B2152",
                "lancet2.head#g03" to "#6B2152",
                "lancet2.head#g04" to "#6B2152",
                "lancet2.head#g05" to "#6B2152",
                "lancet2.head#g06" to "#6B2152",
                "lancet2.head#g07" to "#6B2152",
                "lancet2.head#g08" to "#6B2152",
                "lancet2.head#g09" to "#6B2152",
                "lancet2.head#g10" to "#6B2152",
                "lancet2.head#g11" to "#6B2152",
                "spandrel2" to "#4C1B40",
                "spandrel2#odd" to "#4C1B40")),
            v("ROSE_A-42A6-poudre-framboise-affine", "A6 rose poudré et framboise affiné (LA3 sans vieux rose)", mapOf(
                "lancet2.inner" to "#D6749B",
                "lancet2.inner#g00" to "#D6749B",
                "lancet2.inner#g01" to "#D6749B",
                "lancet2.inner#g02" to "#D6749B",
                "lancet2.inner#g03" to "#D6749B",
                "lancet2.inner#g04" to "#D6749B",
                "lancet2.inner#g05" to "#D6749B",
                "lancet2.inner#g06" to "#D6749B",
                "lancet2.inner#g07" to "#D6749B",
                "lancet2.inner#g08" to "#D6749B",
                "lancet2.inner#g09" to "#D6749B",
                "lancet2.inner#g10" to "#D6749B",
                "lancet2.inner#g11" to "#D6749B",
                "lancet2.middle" to "#C1558A",
                "lancet2.middle#g00" to "#C1558A",
                "lancet2.middle#g01" to "#C1558A",
                "lancet2.middle#g02" to "#C1558A",
                "lancet2.middle#g03" to "#C1558A",
                "lancet2.middle#g04" to "#C1558A",
                "lancet2.middle#g05" to "#C1558A",
                "lancet2.middle#g06" to "#C1558A",
                "lancet2.middle#g07" to "#C1558A",
                "lancet2.middle#g08" to "#C1558A",
                "lancet2.middle#g09" to "#C1558A",
                "lancet2.middle#g10" to "#C1558A",
                "lancet2.middle#g11" to "#C1558A",
                "lancet2.head" to "#A3447A",
                "lancet2.head#g00" to "#A3447A",
                "lancet2.head#g01" to "#A3447A",
                "lancet2.head#g02" to "#A3447A",
                "lancet2.head#g03" to "#A3447A",
                "lancet2.head#g04" to "#A3447A",
                "lancet2.head#g05" to "#A3447A",
                "lancet2.head#g06" to "#A3447A",
                "lancet2.head#g07" to "#A3447A",
                "lancet2.head#g08" to "#A3447A",
                "lancet2.head#g09" to "#A3447A",
                "lancet2.head#g10" to "#A3447A",
                "lancet2.head#g11" to "#A3447A",
                "spandrel2" to "#581745",
                "spandrel2#odd" to "#581745")),
            v("ROSE_A-42A7-rayonnement-mouvement", "A7 rayonnement à plusieurs niveaux avec mouvement vertical (LA4)", mapOf(
                "lancet2.inner" to "#D9668E",
                "lancet2.inner#g00" to "#D9668E",
                "lancet2.inner#g01" to "#D6638C",
                "lancet2.inner#g02" to "#D36089",
                "lancet2.inner#g03" to "#D15D87",
                "lancet2.inner#g04" to "#CE5984",
                "lancet2.inner#g05" to "#CB5682",
                "lancet2.inner#g06" to "#C85380",
                "lancet2.inner#g07" to "#C5507D",
                "lancet2.inner#g08" to "#C24D7B",
                "lancet2.inner#g09" to "#C04A79",
                "lancet2.inner#g10" to "#BD4676",
                "lancet2.inner#g11" to "#BA4374",
                "lancet2.middle" to "#D15B85",
                "lancet2.middle#g00" to "#D15B85",
                "lancet2.middle#g01" to "#CE5883",
                "lancet2.middle#g02" to "#CB5581",
                "lancet2.middle#g03" to "#C8517F",
                "lancet2.middle#g04" to "#C54E7D",
                "lancet2.middle#g05" to "#C24B7B",
                "lancet2.middle#g06" to "#BF4879",
                "lancet2.middle#g07" to "#BC4477",
                "lancet2.middle#g08" to "#B94175",
                "lancet2.middle#g09" to "#B63E73",
                "lancet2.middle#g10" to "#B33A71",
                "lancet2.middle#g11" to "#B0376F",
                "lancet2.head" to "#C94F7C",
                "lancet2.head#g00" to "#C94F7C",
                "lancet2.head#g01" to "#C64C7A",
                "lancet2.head#g02" to "#C24979",
                "lancet2.head#g03" to "#BF4677",
                "lancet2.head#g04" to "#BC4375",
                "lancet2.head#g05" to "#B94074",
                "lancet2.head#g06" to "#B53D72",
                "lancet2.head#g07" to "#B23A71",
                "lancet2.head#g08" to "#AF376F",
                "lancet2.head#g09" to "#AB346D",
                "lancet2.head#g10" to "#A8306C",
                "lancet2.head#g11" to "#A52D6A",
                "spandrel2" to "#521648",
                "spandrel2#odd" to "#440F3C")),
            v("ROSE_A-42A8-synthese-rose-prune", "A8 synthèse rose et prune", mapOf(
                "lancet2.inner" to "#CC5A82",
                "lancet2.inner#g00" to "#CC5A82",
                "lancet2.inner#g01" to "#CC5A82",
                "lancet2.inner#g02" to "#CC5A82",
                "lancet2.inner#g03" to "#CC5A82",
                "lancet2.inner#g04" to "#CC5A82",
                "lancet2.inner#g05" to "#CC5A82",
                "lancet2.inner#g06" to "#CC5A82",
                "lancet2.inner#g07" to "#CC5A82",
                "lancet2.inner#g08" to "#CC5A82",
                "lancet2.inner#g09" to "#CC5A82",
                "lancet2.inner#g10" to "#CC5A82",
                "lancet2.inner#g11" to "#CC5A82",
                "lancet2.middle" to "#9B3B6E",
                "lancet2.middle#g00" to "#9B3B6E",
                "lancet2.middle#g01" to "#9B3B6E",
                "lancet2.middle#g02" to "#9B3B6E",
                "lancet2.middle#g03" to "#9B3B6E",
                "lancet2.middle#g04" to "#9B3B6E",
                "lancet2.middle#g05" to "#9B3B6E",
                "lancet2.middle#g06" to "#9B3B6E",
                "lancet2.middle#g07" to "#9B3B6E",
                "lancet2.middle#g08" to "#9B3B6E",
                "lancet2.middle#g09" to "#9B3B6E",
                "lancet2.middle#g10" to "#9B3B6E",
                "lancet2.middle#g11" to "#9B3B6E",
                "lancet2.head" to "#721552",
                "lancet2.head#g00" to "#721552",
                "lancet2.head#g01" to "#721552",
                "lancet2.head#g02" to "#721552",
                "lancet2.head#g03" to "#721552",
                "lancet2.head#g04" to "#721552",
                "lancet2.head#g05" to "#721552",
                "lancet2.head#g06" to "#721552",
                "lancet2.head#g07" to "#721552",
                "lancet2.head#g08" to "#721552",
                "lancet2.head#g09" to "#721552",
                "lancet2.head#g10" to "#721552",
                "lancet2.head#g11" to "#721552",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39")),
            v("ROSE_A-42B2-grenat-intermediaire", "B2 grenat intermédiaire entre GR1 et J1", mapOf(
                "lancet2.inner" to "#83044A",
                "lancet2.inner#g00" to "#83044A",
                "lancet2.inner#g01" to "#83044A",
                "lancet2.inner#g02" to "#83044A",
                "lancet2.inner#g03" to "#83044A",
                "lancet2.inner#g04" to "#83044A",
                "lancet2.inner#g05" to "#83044A",
                "lancet2.inner#g06" to "#83044A",
                "lancet2.inner#g07" to "#83044A",
                "lancet2.inner#g08" to "#83044A",
                "lancet2.inner#g09" to "#83044A",
                "lancet2.inner#g10" to "#83044A",
                "lancet2.inner#g11" to "#83044A",
                "lancet2.middle" to "#760342",
                "lancet2.middle#g00" to "#760342",
                "lancet2.middle#g01" to "#760342",
                "lancet2.middle#g02" to "#760342",
                "lancet2.middle#g03" to "#760342",
                "lancet2.middle#g04" to "#760342",
                "lancet2.middle#g05" to "#760342",
                "lancet2.middle#g06" to "#760342",
                "lancet2.middle#g07" to "#760342",
                "lancet2.middle#g08" to "#760342",
                "lancet2.middle#g09" to "#760342",
                "lancet2.middle#g10" to "#760342",
                "lancet2.middle#g11" to "#760342",
                "lancet2.head" to "#68023A",
                "lancet2.head#g00" to "#68023A",
                "lancet2.head#g01" to "#68023A",
                "lancet2.head#g02" to "#68023A",
                "lancet2.head#g03" to "#68023A",
                "lancet2.head#g04" to "#68023A",
                "lancet2.head#g05" to "#68023A",
                "lancet2.head#g06" to "#68023A",
                "lancet2.head#g07" to "#68023A",
                "lancet2.head#g08" to "#68023A",
                "lancet2.head#g09" to "#68023A",
                "lancet2.head#g10" to "#68023A",
                "lancet2.head#g11" to "#68023A",
                "spandrel2" to "#53012D",
                "spandrel2#odd" to "#53012D")),
            v("ROSE_A-42C1-lobes-rose-lumineux", "C1 lobes rose lumineux", mapOf(
                "arch_spandrel" to "#E48DA8",
                "head_lune" to "#AE205B")),
            v("ROSE_A-42C2-lobes-framboise", "C2 lobes framboise (= LA5)", mapOf(
                "arch_spandrel" to "#AE205B",
                "head_lune" to "#AE205B")),
            v("ROSE_A-42C3-lobes-rose-prune", "C3 lobes en dégradé rose → prune", mapOf(
                "arch_spandrel#l0" to "#C94F7C",
                "arch_spandrel#l1" to "#B94877",
                "arch_spandrel#l2" to "#AA4272",
                "arch_spandrel#l3" to "#9B3B6C",
                "arch_spandrel#l4" to "#8C3567",
                "arch_spandrel#l5" to "#7D2E61",
                "arch_spandrel#l6" to "#6F285C",
                "arch_spandrel" to "#9B3B6C",
                "head_lune" to "#AE205B")),
            v("ROSE_A-42C4-lobes-roses-alternes", "C4 lobes, deux roses alternés", mapOf(
                "arch_spandrel" to "#CC5A82",
                "arch_spandrel#odd" to "#B73F6E",
                "head_lune" to "#AE205B")),
            v("ROSE_A-42C5-lobes-rose-lumineux-croix-framboise", "C5 lobes rose lumineux, croix framboise", mapOf(
                "arch_spandrel" to "#E48DA8",
                "arch_spandrel#axe" to "#AE205B",
                "head_lune" to "#AE205B")),
            v("ROSE_A-42C6-lobes-framboise-et-rose-alternes", "C6 lobes framboise et rose alternés", mapOf(
                "arch_spandrel" to "#AE205B",
                "arch_spandrel#odd" to "#CC5A82",
                "head_lune" to "#AE205B")),
            v("ROSE_A-42C7-lobes-rose-lumineux-vers-prune", "C7 lobes en dégradé rose lumineux → prune clair", mapOf(
                "arch_spandrel#l0" to "#E696AE",
                "arch_spandrel#l1" to "#DA88A5",
                "arch_spandrel#l2" to "#CD7B9B",
                "arch_spandrel#l3" to "#C16D92",
                "arch_spandrel#l4" to "#B56088",
                "arch_spandrel#l5" to "#A9527F",
                "arch_spandrel#l6" to "#9D4576",
                "arch_spandrel" to "#C16D92",
                "head_lune" to "#AE205B")),
            v("ROSE_A-42X1-LA2-bordure-GR2", "X1 lancettes de LA2, bordure de GR2", mapOf(
                "lancet2.inner" to "#B7366E",
                "lancet2.inner#g00" to "#B7366E",
                "lancet2.inner#g01" to "#B7366E",
                "lancet2.inner#g02" to "#B7366E",
                "lancet2.inner#g03" to "#B7366E",
                "lancet2.inner#g04" to "#B7366E",
                "lancet2.inner#g05" to "#B7366E",
                "lancet2.inner#g06" to "#B7366E",
                "lancet2.inner#g07" to "#B7366E",
                "lancet2.inner#g08" to "#B7366E",
                "lancet2.inner#g09" to "#B7366E",
                "lancet2.inner#g10" to "#B7366E",
                "lancet2.inner#g11" to "#B7366E",
                "lancet2.middle" to "#A53063",
                "lancet2.middle#g00" to "#A53063",
                "lancet2.middle#g01" to "#A53063",
                "lancet2.middle#g02" to "#A53063",
                "lancet2.middle#g03" to "#A53063",
                "lancet2.middle#g04" to "#A53063",
                "lancet2.middle#g05" to "#A53063",
                "lancet2.middle#g06" to "#A53063",
                "lancet2.middle#g07" to "#A53063",
                "lancet2.middle#g08" to "#A53063",
                "lancet2.middle#g09" to "#A53063",
                "lancet2.middle#g10" to "#A53063",
                "lancet2.middle#g11" to "#A53063",
                "lancet2.head" to "#932A58",
                "lancet2.head#g00" to "#932A58",
                "lancet2.head#g01" to "#932A58",
                "lancet2.head#g02" to "#932A58",
                "lancet2.head#g03" to "#932A58",
                "lancet2.head#g04" to "#932A58",
                "lancet2.head#g05" to "#932A58",
                "lancet2.head#g06" to "#932A58",
                "lancet2.head#g07" to "#932A58",
                "lancet2.head#g08" to "#932A58",
                "lancet2.head#g09" to "#932A58",
                "lancet2.head#g10" to "#932A58",
                "lancet2.head#g11" to "#932A58",
                "spandrel2" to "#640237",
                "spandrel2#odd" to "#640237")),
            v("ROSE_A-42X2-LA4-bordure-GR2", "X2 lancettes de LA4, bordure de GR2", mapOf(
                "lancet2.inner" to "#CC5A82",
                "lancet2.inner#g00" to "#CC5A82",
                "lancet2.inner#g01" to "#CC5A82",
                "lancet2.inner#g02" to "#CC5A82",
                "lancet2.inner#g03" to "#CC5A82",
                "lancet2.inner#g04" to "#CC5A82",
                "lancet2.inner#g05" to "#CC5A82",
                "lancet2.inner#g06" to "#CC5A82",
                "lancet2.inner#g07" to "#CC5A82",
                "lancet2.inner#g08" to "#CC5A82",
                "lancet2.inner#g09" to "#CC5A82",
                "lancet2.inner#g10" to "#CC5A82",
                "lancet2.inner#g11" to "#CC5A82",
                "lancet2.middle" to "#C34E79",
                "lancet2.middle#g00" to "#C34E79",
                "lancet2.middle#g01" to "#C34E79",
                "lancet2.middle#g02" to "#C34E79",
                "lancet2.middle#g03" to "#C34E79",
                "lancet2.middle#g04" to "#C34E79",
                "lancet2.middle#g05" to "#C34E79",
                "lancet2.middle#g06" to "#C34E79",
                "lancet2.middle#g07" to "#C34E79",
                "lancet2.middle#g08" to "#C34E79",
                "lancet2.middle#g09" to "#C34E79",
                "lancet2.middle#g10" to "#C34E79",
                "lancet2.middle#g11" to "#C34E79",
                "lancet2.head" to "#BB4271",
                "lancet2.head#g00" to "#BB4271",
                "lancet2.head#g01" to "#BB4271",
                "lancet2.head#g02" to "#BB4271",
                "lancet2.head#g03" to "#BB4271",
                "lancet2.head#g04" to "#BB4271",
                "lancet2.head#g05" to "#BB4271",
                "lancet2.head#g06" to "#BB4271",
                "lancet2.head#g07" to "#BB4271",
                "lancet2.head#g08" to "#BB4271",
                "lancet2.head#g09" to "#BB4271",
                "lancet2.head#g10" to "#BB4271",
                "lancet2.head#g11" to "#BB4271",
                "spandrel2" to "#640237",
                "spandrel2#odd" to "#640237")),
            v("ROSE_A-42X3-LA2-degrade-vertical", "X3 famille de LA2 en dégradé vertical discret", mapOf(
                "lancet2.inner" to "#D34080",
                "lancet2.inner#g00" to "#D34080",
                "lancet2.inner#g01" to "#CF3F7D",
                "lancet2.inner#g02" to "#CA3D7B",
                "lancet2.inner#g03" to "#C63C78",
                "lancet2.inner#g04" to "#C23A75",
                "lancet2.inner#g05" to "#BE3973",
                "lancet2.inner#g06" to "#BA3770",
                "lancet2.inner#g07" to "#B5366D",
                "lancet2.inner#g08" to "#B1346B",
                "lancet2.inner#g09" to "#AD3368",
                "lancet2.inner#g10" to "#A93166",
                "lancet2.inner#g11" to "#A53063",
                "lancet2.middle" to "#C03974",
                "lancet2.middle#g00" to "#C03974",
                "lancet2.middle#g01" to "#BC3871",
                "lancet2.middle#g02" to "#B8366F",
                "lancet2.middle#g03" to "#B4356C",
                "lancet2.middle#g04" to "#AF336A",
                "lancet2.middle#g05" to "#AB3267",
                "lancet2.middle#g06" to "#A73165",
                "lancet2.middle#g07" to "#A32F62",
                "lancet2.middle#g08" to "#9F2E60",
                "lancet2.middle#g09" to "#9B2D5D",
                "lancet2.middle#g10" to "#972B5A",
                "lancet2.middle#g11" to "#932A58",
                "lancet2.head" to "#AE3368",
                "lancet2.head#g00" to "#AE3368",
                "lancet2.head#g01" to "#AA3265",
                "lancet2.head#g02" to "#A63063",
                "lancet2.head#g03" to "#A22F60",
                "lancet2.head#g04" to "#9E2D5E",
                "lancet2.head#g05" to "#9A2C5C",
                "lancet2.head#g06" to "#962B59",
                "lancet2.head#g07" to "#922957",
                "lancet2.head#g08" to "#8E2854",
                "lancet2.head#g09" to "#8A2752",
                "lancet2.head#g10" to "#86254F",
                "lancet2.head#g11" to "#82244D",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39")),
            v("ROSE_A-42X4-LA2-eclaircie", "X4 LA2 éclaircie, lobes framboise, bordure adoucie", mapOf(
                "lancet2.inner" to "#C93C7A",
                "lancet2.inner#g00" to "#C93C7A",
                "lancet2.inner#g01" to "#C93C7A",
                "lancet2.inner#g02" to "#C93C7A",
                "lancet2.inner#g03" to "#C93C7A",
                "lancet2.inner#g04" to "#C93C7A",
                "lancet2.inner#g05" to "#C93C7A",
                "lancet2.inner#g06" to "#C93C7A",
                "lancet2.inner#g07" to "#C93C7A",
                "lancet2.inner#g08" to "#C93C7A",
                "lancet2.inner#g09" to "#C93C7A",
                "lancet2.inner#g10" to "#C93C7A",
                "lancet2.inner#g11" to "#C93C7A",
                "lancet2.middle" to "#B7366E",
                "lancet2.middle#g00" to "#B7366E",
                "lancet2.middle#g01" to "#B7366E",
                "lancet2.middle#g02" to "#B7366E",
                "lancet2.middle#g03" to "#B7366E",
                "lancet2.middle#g04" to "#B7366E",
                "lancet2.middle#g05" to "#B7366E",
                "lancet2.middle#g06" to "#B7366E",
                "lancet2.middle#g07" to "#B7366E",
                "lancet2.middle#g08" to "#B7366E",
                "lancet2.middle#g09" to "#B7366E",
                "lancet2.middle#g10" to "#B7366E",
                "lancet2.middle#g11" to "#B7366E",
                "lancet2.head" to "#A53063",
                "lancet2.head#g00" to "#A53063",
                "lancet2.head#g01" to "#A53063",
                "lancet2.head#g02" to "#A53063",
                "lancet2.head#g03" to "#A53063",
                "lancet2.head#g04" to "#A53063",
                "lancet2.head#g05" to "#A53063",
                "lancet2.head#g06" to "#A53063",
                "lancet2.head#g07" to "#A53063",
                "lancet2.head#g08" to "#A53063",
                "lancet2.head#g09" to "#A53063",
                "lancet2.head#g10" to "#A53063",
                "lancet2.head#g11" to "#A53063",
                "spandrel2" to "#4A1B42",
                "spandrel2#odd" to "#4A1B42")),
        )
    }

    /** Étape 43 (7 déc. 2026), série D (synthèses) proposée par Claude après
     *  l'étape 42 : les deux meilleurs intérieurs (lobes) croisés avec les
     *  trois couronnes en lice. Base LA5 (étape 40) ; cœur, petites lancettes,
     *  écoinçons en dégradé, lunules #AE205B, or, pierre, lumière inchangés.
     *  Intérieurs : C5 = lobes rose lumineux #E48DA8, croix framboise #AE205B
     *  (lobes de 12 h, 3 h, 6 h, 9 h) ; C3 = lobes en dégradé vertical
     *  #C94F7C (haut) → #6F285C (bas).
     *  Couronnes : X1 = lancettes framboise #B7366E / #A53063 / #932A58,
     *  bordure #640237 ; GR1 = lancettes grenat #8C0550 / #7F0448 / #71033F,
     *  bordure #570230 ; LA5 = lancettes prune-aubergine #85165C / #731152 /
     *  #620D48, bordure #410C39.
     *  D1 C5 + X1 ; D2 C5 + GR1 ; D3 C5 + LA5 ; D4 C3 + X1 ; D5 C3 + GR1 ;
     *  D6 C3 + LA5. Références : 42C5, 42C3, 42X1 (étape 42). */
    val ROSE_ABX_PISTES_43: List<Triple<String, String, RosacePalette>> by lazy {
        val la5 = ROSE_ABX_PISTES_40.first { it.first == "ROSE_A-LA5-couronne-prune-aubergine" }
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            la5.third.copy(name = "Rose Laetare — A-$nom (étape 43)", overrides = la5.third.overrides + mm.mapValues { c(it.value) }))
        listOf(
            v("ROSE_A-43D1-croix-couronne-framboise", "43D1 intérieur C5 (croix framboise), couronne X1 (framboise, bordure grenat)", mapOf(
                "arch_spandrel" to "#E48DA8",
                "arch_spandrel#axe" to "#AE205B",
                "head_lune" to "#AE205B",
                "lancet2.inner" to "#B7366E",
                "lancet2.inner#g00" to "#B7366E",
                "lancet2.inner#g01" to "#B7366E",
                "lancet2.inner#g02" to "#B7366E",
                "lancet2.inner#g03" to "#B7366E",
                "lancet2.inner#g04" to "#B7366E",
                "lancet2.inner#g05" to "#B7366E",
                "lancet2.inner#g06" to "#B7366E",
                "lancet2.inner#g07" to "#B7366E",
                "lancet2.inner#g08" to "#B7366E",
                "lancet2.inner#g09" to "#B7366E",
                "lancet2.inner#g10" to "#B7366E",
                "lancet2.inner#g11" to "#B7366E",
                "lancet2.middle" to "#A53063",
                "lancet2.middle#g00" to "#A53063",
                "lancet2.middle#g01" to "#A53063",
                "lancet2.middle#g02" to "#A53063",
                "lancet2.middle#g03" to "#A53063",
                "lancet2.middle#g04" to "#A53063",
                "lancet2.middle#g05" to "#A53063",
                "lancet2.middle#g06" to "#A53063",
                "lancet2.middle#g07" to "#A53063",
                "lancet2.middle#g08" to "#A53063",
                "lancet2.middle#g09" to "#A53063",
                "lancet2.middle#g10" to "#A53063",
                "lancet2.middle#g11" to "#A53063",
                "lancet2.head" to "#932A58",
                "lancet2.head#g00" to "#932A58",
                "lancet2.head#g01" to "#932A58",
                "lancet2.head#g02" to "#932A58",
                "lancet2.head#g03" to "#932A58",
                "lancet2.head#g04" to "#932A58",
                "lancet2.head#g05" to "#932A58",
                "lancet2.head#g06" to "#932A58",
                "lancet2.head#g07" to "#932A58",
                "lancet2.head#g08" to "#932A58",
                "lancet2.head#g09" to "#932A58",
                "lancet2.head#g10" to "#932A58",
                "lancet2.head#g11" to "#932A58",
                "spandrel2" to "#640237",
                "spandrel2#odd" to "#640237")),
            v("ROSE_A-43D2-croix-couronne-grenat", "43D2 intérieur C5, couronne GR1 (grenat)", mapOf(
                "arch_spandrel" to "#E48DA8",
                "arch_spandrel#axe" to "#AE205B",
                "head_lune" to "#AE205B",
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#570230",
                "spandrel2#odd" to "#570230")),
            v("ROSE_A-43D3-croix-couronne-prune", "43D3 intérieur C5, couronne LA5 (prune-aubergine)", mapOf(
                "arch_spandrel" to "#E48DA8",
                "arch_spandrel#axe" to "#AE205B",
                "head_lune" to "#AE205B")),
            v("ROSE_A-43D4-rose-prune-couronne-framboise", "43D4 intérieur C3 (lobes rose → prune), couronne X1", mapOf(
                "arch_spandrel#l0" to "#C94F7C",
                "arch_spandrel#l1" to "#B94877",
                "arch_spandrel#l2" to "#AA4272",
                "arch_spandrel#l3" to "#9B3B6C",
                "arch_spandrel#l4" to "#8C3567",
                "arch_spandrel#l5" to "#7D2E61",
                "arch_spandrel#l6" to "#6F285C",
                "arch_spandrel" to "#9B3B6C",
                "head_lune" to "#AE205B",
                "lancet2.inner" to "#B7366E",
                "lancet2.inner#g00" to "#B7366E",
                "lancet2.inner#g01" to "#B7366E",
                "lancet2.inner#g02" to "#B7366E",
                "lancet2.inner#g03" to "#B7366E",
                "lancet2.inner#g04" to "#B7366E",
                "lancet2.inner#g05" to "#B7366E",
                "lancet2.inner#g06" to "#B7366E",
                "lancet2.inner#g07" to "#B7366E",
                "lancet2.inner#g08" to "#B7366E",
                "lancet2.inner#g09" to "#B7366E",
                "lancet2.inner#g10" to "#B7366E",
                "lancet2.inner#g11" to "#B7366E",
                "lancet2.middle" to "#A53063",
                "lancet2.middle#g00" to "#A53063",
                "lancet2.middle#g01" to "#A53063",
                "lancet2.middle#g02" to "#A53063",
                "lancet2.middle#g03" to "#A53063",
                "lancet2.middle#g04" to "#A53063",
                "lancet2.middle#g05" to "#A53063",
                "lancet2.middle#g06" to "#A53063",
                "lancet2.middle#g07" to "#A53063",
                "lancet2.middle#g08" to "#A53063",
                "lancet2.middle#g09" to "#A53063",
                "lancet2.middle#g10" to "#A53063",
                "lancet2.middle#g11" to "#A53063",
                "lancet2.head" to "#932A58",
                "lancet2.head#g00" to "#932A58",
                "lancet2.head#g01" to "#932A58",
                "lancet2.head#g02" to "#932A58",
                "lancet2.head#g03" to "#932A58",
                "lancet2.head#g04" to "#932A58",
                "lancet2.head#g05" to "#932A58",
                "lancet2.head#g06" to "#932A58",
                "lancet2.head#g07" to "#932A58",
                "lancet2.head#g08" to "#932A58",
                "lancet2.head#g09" to "#932A58",
                "lancet2.head#g10" to "#932A58",
                "lancet2.head#g11" to "#932A58",
                "spandrel2" to "#640237",
                "spandrel2#odd" to "#640237")),
            v("ROSE_A-43D5-rose-prune-couronne-grenat", "43D5 intérieur C3, couronne GR1", mapOf(
                "arch_spandrel#l0" to "#C94F7C",
                "arch_spandrel#l1" to "#B94877",
                "arch_spandrel#l2" to "#AA4272",
                "arch_spandrel#l3" to "#9B3B6C",
                "arch_spandrel#l4" to "#8C3567",
                "arch_spandrel#l5" to "#7D2E61",
                "arch_spandrel#l6" to "#6F285C",
                "arch_spandrel" to "#9B3B6C",
                "head_lune" to "#AE205B",
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#570230",
                "spandrel2#odd" to "#570230")),
            v("ROSE_A-43D6-rose-prune-couronne-prune", "43D6 intérieur C3, couronne LA5", mapOf(
                "arch_spandrel#l0" to "#C94F7C",
                "arch_spandrel#l1" to "#B94877",
                "arch_spandrel#l2" to "#AA4272",
                "arch_spandrel#l3" to "#9B3B6C",
                "arch_spandrel#l4" to "#8C3567",
                "arch_spandrel#l5" to "#7D2E61",
                "arch_spandrel#l6" to "#6F285C",
                "arch_spandrel" to "#9B3B6C",
                "head_lune" to "#AE205B")),
        )
    }

    /** Étape 44 (7 déc. 2026), demande de Laetitia : les 12 pétales autour de
     *  l'oculus (croix framboise #C33E64 à 12 h, 3 h, 6 h, 9 h ; les autres
     *  #F5D4DE et #EFA5BA en tourbillon) et les 12 lobes doivent avoir la même
     *  teinte, lobe par lobe (chaque lobe est dans l'axe d'un pétale).
     *  P1 à P3 : les lobes reprennent exactement les teintes des pétales
     *  (#C33E64 / #F5D4DE / #EFA5BA, même placement) ; lunules #AE205B.
     *  G1 à G3 : pétales et lobes dans le dégradé vertical de C3, #C94F7C
     *  (haut) → #6F285C (bas), par pas de 30° ; lunules #AE205B.
     *  Couronnes : X1 (framboise #B7366E / #A53063 / #932A58, bordure
     *  #640237), GR1 (grenat #8C0550 / #7F0448 / #71033F, bordure #570230),
     *  LA5 (prune-aubergine #85165C / #731152 / #620D48, bordure #410C39).
     *  Base LA5 ; le reste inchangé. */
    val ROSE_ABX_PISTES_44: List<Triple<String, String, RosacePalette>> by lazy {
        val la5 = ROSE_ABX_PISTES_40.first { it.first == "ROSE_A-LA5-couronne-prune-aubergine" }
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            la5.third.copy(name = "Rose Laetare — A-$nom (étape 44)", overrides = la5.third.overrides + mm.mapValues { c(it.value) }))
        listOf(
            v("ROSE_A-44P1-lobes-petales-couronne-framboise", "44P1 lobes = pétales, couronne X1", mapOf(
                "arch_spandrel#l0" to "#C33E64",
                "arch_spandrel#l1" to "#F5D4DE",
                "arch_spandrel#l2" to "#EFA5BA",
                "arch_spandrel#l3" to "#C33E64",
                "arch_spandrel#l4" to "#EFA5BA",
                "arch_spandrel#l5" to "#F5D4DE",
                "arch_spandrel#l6" to "#C33E64",
                "arch_spandrel" to "#C33E64",
                "head_lune" to "#AE205B",
                "lancet2.inner" to "#B7366E",
                "lancet2.inner#g00" to "#B7366E",
                "lancet2.inner#g01" to "#B7366E",
                "lancet2.inner#g02" to "#B7366E",
                "lancet2.inner#g03" to "#B7366E",
                "lancet2.inner#g04" to "#B7366E",
                "lancet2.inner#g05" to "#B7366E",
                "lancet2.inner#g06" to "#B7366E",
                "lancet2.inner#g07" to "#B7366E",
                "lancet2.inner#g08" to "#B7366E",
                "lancet2.inner#g09" to "#B7366E",
                "lancet2.inner#g10" to "#B7366E",
                "lancet2.inner#g11" to "#B7366E",
                "lancet2.middle" to "#A53063",
                "lancet2.middle#g00" to "#A53063",
                "lancet2.middle#g01" to "#A53063",
                "lancet2.middle#g02" to "#A53063",
                "lancet2.middle#g03" to "#A53063",
                "lancet2.middle#g04" to "#A53063",
                "lancet2.middle#g05" to "#A53063",
                "lancet2.middle#g06" to "#A53063",
                "lancet2.middle#g07" to "#A53063",
                "lancet2.middle#g08" to "#A53063",
                "lancet2.middle#g09" to "#A53063",
                "lancet2.middle#g10" to "#A53063",
                "lancet2.middle#g11" to "#A53063",
                "lancet2.head" to "#932A58",
                "lancet2.head#g00" to "#932A58",
                "lancet2.head#g01" to "#932A58",
                "lancet2.head#g02" to "#932A58",
                "lancet2.head#g03" to "#932A58",
                "lancet2.head#g04" to "#932A58",
                "lancet2.head#g05" to "#932A58",
                "lancet2.head#g06" to "#932A58",
                "lancet2.head#g07" to "#932A58",
                "lancet2.head#g08" to "#932A58",
                "lancet2.head#g09" to "#932A58",
                "lancet2.head#g10" to "#932A58",
                "lancet2.head#g11" to "#932A58",
                "spandrel2" to "#640237",
                "spandrel2#odd" to "#640237")),
            v("ROSE_A-44P2-lobes-petales-couronne-grenat", "44P2 lobes = pétales, couronne GR1", mapOf(
                "arch_spandrel#l0" to "#C33E64",
                "arch_spandrel#l1" to "#F5D4DE",
                "arch_spandrel#l2" to "#EFA5BA",
                "arch_spandrel#l3" to "#C33E64",
                "arch_spandrel#l4" to "#EFA5BA",
                "arch_spandrel#l5" to "#F5D4DE",
                "arch_spandrel#l6" to "#C33E64",
                "arch_spandrel" to "#C33E64",
                "head_lune" to "#AE205B",
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#570230",
                "spandrel2#odd" to "#570230")),
            v("ROSE_A-44P3-lobes-petales-couronne-prune", "44P3 lobes = pétales, couronne LA5", mapOf(
                "arch_spandrel#l0" to "#C33E64",
                "arch_spandrel#l1" to "#F5D4DE",
                "arch_spandrel#l2" to "#EFA5BA",
                "arch_spandrel#l3" to "#C33E64",
                "arch_spandrel#l4" to "#EFA5BA",
                "arch_spandrel#l5" to "#F5D4DE",
                "arch_spandrel#l6" to "#C33E64",
                "arch_spandrel" to "#C33E64",
                "head_lune" to "#AE205B")),
            v("ROSE_A-44G1-petales-degrade-couronne-framboise", "44G1 pétales et lobes en dégradé rose → prune, couronne X1", mapOf(
                "oc_lancet#l0" to "#C94F7C",
                "oc_lancet#l1" to "#B94877",
                "oc_lancet#l2" to "#AA4272",
                "oc_lancet#l3" to "#9B3B6C",
                "oc_lancet#l4" to "#8C3567",
                "oc_lancet#l5" to "#7D2E61",
                "oc_lancet#l6" to "#6F285C",
                "arch_spandrel#l0" to "#C94F7C",
                "arch_spandrel#l1" to "#B94877",
                "arch_spandrel#l2" to "#AA4272",
                "arch_spandrel#l3" to "#9B3B6C",
                "arch_spandrel#l4" to "#8C3567",
                "arch_spandrel#l5" to "#7D2E61",
                "arch_spandrel#l6" to "#6F285C",
                "arch_spandrel" to "#9B3B6C",
                "head_lune" to "#AE205B",
                "lancet2.inner" to "#B7366E",
                "lancet2.inner#g00" to "#B7366E",
                "lancet2.inner#g01" to "#B7366E",
                "lancet2.inner#g02" to "#B7366E",
                "lancet2.inner#g03" to "#B7366E",
                "lancet2.inner#g04" to "#B7366E",
                "lancet2.inner#g05" to "#B7366E",
                "lancet2.inner#g06" to "#B7366E",
                "lancet2.inner#g07" to "#B7366E",
                "lancet2.inner#g08" to "#B7366E",
                "lancet2.inner#g09" to "#B7366E",
                "lancet2.inner#g10" to "#B7366E",
                "lancet2.inner#g11" to "#B7366E",
                "lancet2.middle" to "#A53063",
                "lancet2.middle#g00" to "#A53063",
                "lancet2.middle#g01" to "#A53063",
                "lancet2.middle#g02" to "#A53063",
                "lancet2.middle#g03" to "#A53063",
                "lancet2.middle#g04" to "#A53063",
                "lancet2.middle#g05" to "#A53063",
                "lancet2.middle#g06" to "#A53063",
                "lancet2.middle#g07" to "#A53063",
                "lancet2.middle#g08" to "#A53063",
                "lancet2.middle#g09" to "#A53063",
                "lancet2.middle#g10" to "#A53063",
                "lancet2.middle#g11" to "#A53063",
                "lancet2.head" to "#932A58",
                "lancet2.head#g00" to "#932A58",
                "lancet2.head#g01" to "#932A58",
                "lancet2.head#g02" to "#932A58",
                "lancet2.head#g03" to "#932A58",
                "lancet2.head#g04" to "#932A58",
                "lancet2.head#g05" to "#932A58",
                "lancet2.head#g06" to "#932A58",
                "lancet2.head#g07" to "#932A58",
                "lancet2.head#g08" to "#932A58",
                "lancet2.head#g09" to "#932A58",
                "lancet2.head#g10" to "#932A58",
                "lancet2.head#g11" to "#932A58",
                "spandrel2" to "#640237",
                "spandrel2#odd" to "#640237")),
            v("ROSE_A-44G2-petales-degrade-couronne-grenat", "44G2 pétales et lobes en dégradé rose → prune, couronne GR1", mapOf(
                "oc_lancet#l0" to "#C94F7C",
                "oc_lancet#l1" to "#B94877",
                "oc_lancet#l2" to "#AA4272",
                "oc_lancet#l3" to "#9B3B6C",
                "oc_lancet#l4" to "#8C3567",
                "oc_lancet#l5" to "#7D2E61",
                "oc_lancet#l6" to "#6F285C",
                "arch_spandrel#l0" to "#C94F7C",
                "arch_spandrel#l1" to "#B94877",
                "arch_spandrel#l2" to "#AA4272",
                "arch_spandrel#l3" to "#9B3B6C",
                "arch_spandrel#l4" to "#8C3567",
                "arch_spandrel#l5" to "#7D2E61",
                "arch_spandrel#l6" to "#6F285C",
                "arch_spandrel" to "#9B3B6C",
                "head_lune" to "#AE205B",
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#570230",
                "spandrel2#odd" to "#570230")),
            v("ROSE_A-44G3-petales-degrade-couronne-prune", "44G3 pétales et lobes en dégradé rose → prune, couronne LA5", mapOf(
                "oc_lancet#l0" to "#C94F7C",
                "oc_lancet#l1" to "#B94877",
                "oc_lancet#l2" to "#AA4272",
                "oc_lancet#l3" to "#9B3B6C",
                "oc_lancet#l4" to "#8C3567",
                "oc_lancet#l5" to "#7D2E61",
                "oc_lancet#l6" to "#6F285C",
                "arch_spandrel#l0" to "#C94F7C",
                "arch_spandrel#l1" to "#B94877",
                "arch_spandrel#l2" to "#AA4272",
                "arch_spandrel#l3" to "#9B3B6C",
                "arch_spandrel#l4" to "#8C3567",
                "arch_spandrel#l5" to "#7D2E61",
                "arch_spandrel#l6" to "#6F285C",
                "arch_spandrel" to "#9B3B6C",
                "head_lune" to "#AE205B")),
        )
    }

    /** Étape 45 (7 déc. 2026) : 44P2 et 44P3 avec les 8 lobes pâles tous en
     *  rose Laetare #EFA5BA (au lieu de #F5D4DE / #EFA5BA en tourbillon), pour
     *  détacher l'étoile des écoinçons clairs et sertir l'or dans un rose un
     *  peu plus soutenu. Pétales de l'oculus inchangés (croix #C33E64,
     *  tourbillon #F5D4DE / #EFA5BA) ; lobes des axes #C33E64 ; lunules
     *  #AE205B. Références : 44P2, 44P3. */
    val ROSE_ABX_PISTES_45: List<Triple<String, String, RosacePalette>> by lazy {
        val la5 = ROSE_ABX_PISTES_40.first { it.first == "ROSE_A-LA5-couronne-prune-aubergine" }
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            la5.third.copy(name = "Rose Laetare — A-$nom (étape 45)", overrides = la5.third.overrides + mm.mapValues { c(it.value) }))
        val e44 = ROSE_ABX_PISTES_44.associateBy { it.first }
        listOf(e44.getValue("ROSE_A-44P2-lobes-petales-couronne-grenat"), e44.getValue("ROSE_A-44P3-lobes-petales-couronne-prune"),
            v("ROSE_A-45P2b-lobes-laetare-couronne-grenat", "45P2b 44P2 avec lobes pâles #EFA5BA", mapOf(
                "arch_spandrel#l0" to "#C33E64",
                "arch_spandrel#l1" to "#EFA5BA",
                "arch_spandrel#l2" to "#EFA5BA",
                "arch_spandrel#l3" to "#C33E64",
                "arch_spandrel#l4" to "#EFA5BA",
                "arch_spandrel#l5" to "#EFA5BA",
                "arch_spandrel#l6" to "#C33E64",
                "arch_spandrel" to "#EFA5BA",
                "head_lune" to "#AE205B",
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#570230",
                "spandrel2#odd" to "#570230")),
            v("ROSE_A-45P3b-lobes-laetare-couronne-prune", "45P3b 44P3 avec lobes pâles #EFA5BA", mapOf(
                "arch_spandrel#l0" to "#C33E64",
                "arch_spandrel#l1" to "#EFA5BA",
                "arch_spandrel#l2" to "#EFA5BA",
                "arch_spandrel#l3" to "#C33E64",
                "arch_spandrel#l4" to "#EFA5BA",
                "arch_spandrel#l5" to "#EFA5BA",
                "arch_spandrel#l6" to "#C33E64",
                "arch_spandrel" to "#EFA5BA",
                "head_lune" to "#AE205B")),
        )
    }

    /** Étape 46 (7 déc. 2026) : 45P2b (couronne grenat GR1, lobes = pétales,
     *  lobes pâles #EFA5BA) avec la bordure extérieure exactement de la teinte
     *  de la bande extérieure de B1-F et B2-F (deepBig #4F0329, au lieu de
     *  #570230), pour unifier le pourtour des trois rosaces. B1-F et B2-F1
     *  (étape 9) réexportées à côté pour comparaison. */
    val ROSE_ABX_PISTES_46: List<Triple<String, String, RosacePalette>> by lazy {
        val p2b = ROSE_ABX_PISTES_45.first { it.first == "ROSE_A-45P2b-lobes-laetare-couronne-grenat" }
        val e9 = ROSE_ABX_PISTES_9.associateBy { it.first }
        listOf(p2b,
            Triple("ROSE_A-46-P2b-bordure-B", "A", p2b.third.copy(name = "Rose Laetare — A-46 45P2b avec la bordure de B1 / B2 (étape 46)",
                overrides = p2b.third.overrides + mapOf("spandrel2" to c("#4F0329"), "spandrel2#odd" to c("#4F0329")))),
            e9.getValue("ROSE_B1-F-fond-rose-cristal"), e9.getValue("ROSE_B2-F1-temoin"))
    }

    /** Étape 47 (7 déc. 2026). Avis de Laetitia : la croix framboise des
     *  lobes (12 h, 3 h, 6 h, 9 h) et des pétales autour de l'oculus fait
     *  « artificiel, primitif, forcé ». Avis de ChatGPT : garder une piste
     *  prune, adoucie. Base 45P2b (étape 45) sans la croix ; lunules #AE205B,
     *  cœur, petites lancettes, écoinçons, or, pierre, lumière inchangés.
     *  Intérieurs (lignes) :
     *  V pétales en dégradé vertical #F5D4DE / #EEBAC9 / #E6A0B3 / #DD859D / #D87892 / #CE5D7B / #C33E64 (haut → bas, pas de 30°) ; lobes
     *    en dégradé vertical décalé vers le soutenu #E6A0B3 / #E293A8 / #DD859D / #D36B86 / #CE5D7B / #C94E70 / #C33E64 (l'or n'est jamais
     *    posé sur le rose le plus pâle) ;
     *  A pétales alternés #F5D4DE / #EFA5BA (sans croix) ; lobes unis #DD859D ;
     *  N pétales unis #F5D4DE (lumière nacrée) ; lobes en dégradé comme V.
     *  Couronnes (colonnes) :
     *  G GR1 #8C0550 / #7F0448 / #71033F, bordure #4F0329 (celle de B1 / B2) ;
     *  P LA5 #85165C / #731152 / #620D48, bordure #410C39 ;
     *  H hybride grenat-prune (≈ 350°) #890E58 / #7B0A50 / #6E0649, bordure #4F0329 ;
     *  S prune assouplie par la clarté (et non par la désaturation)
     *    #942B6B / #842261 / #751956, bordure #4E1741. */
    val ROSE_ABX_PISTES_47: List<Triple<String, String, RosacePalette>> by lazy {
        val p2b = ROSE_ABX_PISTES_45.first { it.first == "ROSE_A-45P2b-lobes-laetare-couronne-grenat" }.third
        val base = p2b.overrides.filterKeys { !it.startsWith("oc_lancet") && !it.startsWith("arch_spandrel") }
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            p2b.copy(name = "Rose Laetare — A-$nom (étape 47)", overrides = base + mm.mapValues { c(it.value) }))
        listOf(
            v("ROSE_A-47VG", "47VG pétales et lobes en dégradé vertical, couronne grenat GR1", mapOf(
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64")),
            v("ROSE_A-47VP", "47VP pétales et lobes en dégradé vertical, couronne prune-aubergine LA5", mapOf(
                "lancet2.inner" to "#85165C",
                "lancet2.inner#g00" to "#85165C",
                "lancet2.inner#g01" to "#85165C",
                "lancet2.inner#g02" to "#85165C",
                "lancet2.inner#g03" to "#85165C",
                "lancet2.inner#g04" to "#85165C",
                "lancet2.inner#g05" to "#85165C",
                "lancet2.inner#g06" to "#85165C",
                "lancet2.inner#g07" to "#85165C",
                "lancet2.inner#g08" to "#85165C",
                "lancet2.inner#g09" to "#85165C",
                "lancet2.inner#g10" to "#85165C",
                "lancet2.inner#g11" to "#85165C",
                "lancet2.middle" to "#731152",
                "lancet2.middle#g00" to "#731152",
                "lancet2.middle#g01" to "#731152",
                "lancet2.middle#g02" to "#731152",
                "lancet2.middle#g03" to "#731152",
                "lancet2.middle#g04" to "#731152",
                "lancet2.middle#g05" to "#731152",
                "lancet2.middle#g06" to "#731152",
                "lancet2.middle#g07" to "#731152",
                "lancet2.middle#g08" to "#731152",
                "lancet2.middle#g09" to "#731152",
                "lancet2.middle#g10" to "#731152",
                "lancet2.middle#g11" to "#731152",
                "lancet2.head" to "#620D48",
                "lancet2.head#g00" to "#620D48",
                "lancet2.head#g01" to "#620D48",
                "lancet2.head#g02" to "#620D48",
                "lancet2.head#g03" to "#620D48",
                "lancet2.head#g04" to "#620D48",
                "lancet2.head#g05" to "#620D48",
                "lancet2.head#g06" to "#620D48",
                "lancet2.head#g07" to "#620D48",
                "lancet2.head#g08" to "#620D48",
                "lancet2.head#g09" to "#620D48",
                "lancet2.head#g10" to "#620D48",
                "lancet2.head#g11" to "#620D48",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64")),
            v("ROSE_A-47VH", "47VH pétales et lobes en dégradé vertical, couronne grenat-prune 350°", mapOf(
                "lancet2.inner" to "#890E58",
                "lancet2.inner#g00" to "#890E58",
                "lancet2.inner#g01" to "#890E58",
                "lancet2.inner#g02" to "#890E58",
                "lancet2.inner#g03" to "#890E58",
                "lancet2.inner#g04" to "#890E58",
                "lancet2.inner#g05" to "#890E58",
                "lancet2.inner#g06" to "#890E58",
                "lancet2.inner#g07" to "#890E58",
                "lancet2.inner#g08" to "#890E58",
                "lancet2.inner#g09" to "#890E58",
                "lancet2.inner#g10" to "#890E58",
                "lancet2.inner#g11" to "#890E58",
                "lancet2.middle" to "#7B0A50",
                "lancet2.middle#g00" to "#7B0A50",
                "lancet2.middle#g01" to "#7B0A50",
                "lancet2.middle#g02" to "#7B0A50",
                "lancet2.middle#g03" to "#7B0A50",
                "lancet2.middle#g04" to "#7B0A50",
                "lancet2.middle#g05" to "#7B0A50",
                "lancet2.middle#g06" to "#7B0A50",
                "lancet2.middle#g07" to "#7B0A50",
                "lancet2.middle#g08" to "#7B0A50",
                "lancet2.middle#g09" to "#7B0A50",
                "lancet2.middle#g10" to "#7B0A50",
                "lancet2.middle#g11" to "#7B0A50",
                "lancet2.head" to "#6E0649",
                "lancet2.head#g00" to "#6E0649",
                "lancet2.head#g01" to "#6E0649",
                "lancet2.head#g02" to "#6E0649",
                "lancet2.head#g03" to "#6E0649",
                "lancet2.head#g04" to "#6E0649",
                "lancet2.head#g05" to "#6E0649",
                "lancet2.head#g06" to "#6E0649",
                "lancet2.head#g07" to "#6E0649",
                "lancet2.head#g08" to "#6E0649",
                "lancet2.head#g09" to "#6E0649",
                "lancet2.head#g10" to "#6E0649",
                "lancet2.head#g11" to "#6E0649",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64")),
            v("ROSE_A-47VS", "47VS pétales et lobes en dégradé vertical, couronne prune assouplie", mapOf(
                "lancet2.inner" to "#942B6B",
                "lancet2.inner#g00" to "#942B6B",
                "lancet2.inner#g01" to "#942B6B",
                "lancet2.inner#g02" to "#942B6B",
                "lancet2.inner#g03" to "#942B6B",
                "lancet2.inner#g04" to "#942B6B",
                "lancet2.inner#g05" to "#942B6B",
                "lancet2.inner#g06" to "#942B6B",
                "lancet2.inner#g07" to "#942B6B",
                "lancet2.inner#g08" to "#942B6B",
                "lancet2.inner#g09" to "#942B6B",
                "lancet2.inner#g10" to "#942B6B",
                "lancet2.inner#g11" to "#942B6B",
                "lancet2.middle" to "#842261",
                "lancet2.middle#g00" to "#842261",
                "lancet2.middle#g01" to "#842261",
                "lancet2.middle#g02" to "#842261",
                "lancet2.middle#g03" to "#842261",
                "lancet2.middle#g04" to "#842261",
                "lancet2.middle#g05" to "#842261",
                "lancet2.middle#g06" to "#842261",
                "lancet2.middle#g07" to "#842261",
                "lancet2.middle#g08" to "#842261",
                "lancet2.middle#g09" to "#842261",
                "lancet2.middle#g10" to "#842261",
                "lancet2.middle#g11" to "#842261",
                "lancet2.head" to "#751956",
                "lancet2.head#g00" to "#751956",
                "lancet2.head#g01" to "#751956",
                "lancet2.head#g02" to "#751956",
                "lancet2.head#g03" to "#751956",
                "lancet2.head#g04" to "#751956",
                "lancet2.head#g05" to "#751956",
                "lancet2.head#g06" to "#751956",
                "lancet2.head#g07" to "#751956",
                "lancet2.head#g08" to "#751956",
                "lancet2.head#g09" to "#751956",
                "lancet2.head#g10" to "#751956",
                "lancet2.head#g11" to "#751956",
                "spandrel2" to "#4E1741",
                "spandrel2#odd" to "#4E1741",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64")),
            v("ROSE_A-47AG", "47AG pétales alternés cristal / Laetare, lobes #DD859D, couronne grenat GR1", mapOf(
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet" to "#F5D4DE",
                "oc_lancet#odd" to "#EFA5BA",
                "arch_spandrel" to "#DD859D")),
            v("ROSE_A-47AP", "47AP pétales alternés cristal / Laetare, lobes #DD859D, couronne prune-aubergine LA5", mapOf(
                "lancet2.inner" to "#85165C",
                "lancet2.inner#g00" to "#85165C",
                "lancet2.inner#g01" to "#85165C",
                "lancet2.inner#g02" to "#85165C",
                "lancet2.inner#g03" to "#85165C",
                "lancet2.inner#g04" to "#85165C",
                "lancet2.inner#g05" to "#85165C",
                "lancet2.inner#g06" to "#85165C",
                "lancet2.inner#g07" to "#85165C",
                "lancet2.inner#g08" to "#85165C",
                "lancet2.inner#g09" to "#85165C",
                "lancet2.inner#g10" to "#85165C",
                "lancet2.inner#g11" to "#85165C",
                "lancet2.middle" to "#731152",
                "lancet2.middle#g00" to "#731152",
                "lancet2.middle#g01" to "#731152",
                "lancet2.middle#g02" to "#731152",
                "lancet2.middle#g03" to "#731152",
                "lancet2.middle#g04" to "#731152",
                "lancet2.middle#g05" to "#731152",
                "lancet2.middle#g06" to "#731152",
                "lancet2.middle#g07" to "#731152",
                "lancet2.middle#g08" to "#731152",
                "lancet2.middle#g09" to "#731152",
                "lancet2.middle#g10" to "#731152",
                "lancet2.middle#g11" to "#731152",
                "lancet2.head" to "#620D48",
                "lancet2.head#g00" to "#620D48",
                "lancet2.head#g01" to "#620D48",
                "lancet2.head#g02" to "#620D48",
                "lancet2.head#g03" to "#620D48",
                "lancet2.head#g04" to "#620D48",
                "lancet2.head#g05" to "#620D48",
                "lancet2.head#g06" to "#620D48",
                "lancet2.head#g07" to "#620D48",
                "lancet2.head#g08" to "#620D48",
                "lancet2.head#g09" to "#620D48",
                "lancet2.head#g10" to "#620D48",
                "lancet2.head#g11" to "#620D48",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39",
                "oc_lancet" to "#F5D4DE",
                "oc_lancet#odd" to "#EFA5BA",
                "arch_spandrel" to "#DD859D")),
            v("ROSE_A-47AH", "47AH pétales alternés cristal / Laetare, lobes #DD859D, couronne grenat-prune 350°", mapOf(
                "lancet2.inner" to "#890E58",
                "lancet2.inner#g00" to "#890E58",
                "lancet2.inner#g01" to "#890E58",
                "lancet2.inner#g02" to "#890E58",
                "lancet2.inner#g03" to "#890E58",
                "lancet2.inner#g04" to "#890E58",
                "lancet2.inner#g05" to "#890E58",
                "lancet2.inner#g06" to "#890E58",
                "lancet2.inner#g07" to "#890E58",
                "lancet2.inner#g08" to "#890E58",
                "lancet2.inner#g09" to "#890E58",
                "lancet2.inner#g10" to "#890E58",
                "lancet2.inner#g11" to "#890E58",
                "lancet2.middle" to "#7B0A50",
                "lancet2.middle#g00" to "#7B0A50",
                "lancet2.middle#g01" to "#7B0A50",
                "lancet2.middle#g02" to "#7B0A50",
                "lancet2.middle#g03" to "#7B0A50",
                "lancet2.middle#g04" to "#7B0A50",
                "lancet2.middle#g05" to "#7B0A50",
                "lancet2.middle#g06" to "#7B0A50",
                "lancet2.middle#g07" to "#7B0A50",
                "lancet2.middle#g08" to "#7B0A50",
                "lancet2.middle#g09" to "#7B0A50",
                "lancet2.middle#g10" to "#7B0A50",
                "lancet2.middle#g11" to "#7B0A50",
                "lancet2.head" to "#6E0649",
                "lancet2.head#g00" to "#6E0649",
                "lancet2.head#g01" to "#6E0649",
                "lancet2.head#g02" to "#6E0649",
                "lancet2.head#g03" to "#6E0649",
                "lancet2.head#g04" to "#6E0649",
                "lancet2.head#g05" to "#6E0649",
                "lancet2.head#g06" to "#6E0649",
                "lancet2.head#g07" to "#6E0649",
                "lancet2.head#g08" to "#6E0649",
                "lancet2.head#g09" to "#6E0649",
                "lancet2.head#g10" to "#6E0649",
                "lancet2.head#g11" to "#6E0649",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet" to "#F5D4DE",
                "oc_lancet#odd" to "#EFA5BA",
                "arch_spandrel" to "#DD859D")),
            v("ROSE_A-47AS", "47AS pétales alternés cristal / Laetare, lobes #DD859D, couronne prune assouplie", mapOf(
                "lancet2.inner" to "#942B6B",
                "lancet2.inner#g00" to "#942B6B",
                "lancet2.inner#g01" to "#942B6B",
                "lancet2.inner#g02" to "#942B6B",
                "lancet2.inner#g03" to "#942B6B",
                "lancet2.inner#g04" to "#942B6B",
                "lancet2.inner#g05" to "#942B6B",
                "lancet2.inner#g06" to "#942B6B",
                "lancet2.inner#g07" to "#942B6B",
                "lancet2.inner#g08" to "#942B6B",
                "lancet2.inner#g09" to "#942B6B",
                "lancet2.inner#g10" to "#942B6B",
                "lancet2.inner#g11" to "#942B6B",
                "lancet2.middle" to "#842261",
                "lancet2.middle#g00" to "#842261",
                "lancet2.middle#g01" to "#842261",
                "lancet2.middle#g02" to "#842261",
                "lancet2.middle#g03" to "#842261",
                "lancet2.middle#g04" to "#842261",
                "lancet2.middle#g05" to "#842261",
                "lancet2.middle#g06" to "#842261",
                "lancet2.middle#g07" to "#842261",
                "lancet2.middle#g08" to "#842261",
                "lancet2.middle#g09" to "#842261",
                "lancet2.middle#g10" to "#842261",
                "lancet2.middle#g11" to "#842261",
                "lancet2.head" to "#751956",
                "lancet2.head#g00" to "#751956",
                "lancet2.head#g01" to "#751956",
                "lancet2.head#g02" to "#751956",
                "lancet2.head#g03" to "#751956",
                "lancet2.head#g04" to "#751956",
                "lancet2.head#g05" to "#751956",
                "lancet2.head#g06" to "#751956",
                "lancet2.head#g07" to "#751956",
                "lancet2.head#g08" to "#751956",
                "lancet2.head#g09" to "#751956",
                "lancet2.head#g10" to "#751956",
                "lancet2.head#g11" to "#751956",
                "spandrel2" to "#4E1741",
                "spandrel2#odd" to "#4E1741",
                "oc_lancet" to "#F5D4DE",
                "oc_lancet#odd" to "#EFA5BA",
                "arch_spandrel" to "#DD859D")),
            v("ROSE_A-47NG", "47NG pétales nacrés unis, lobes en dégradé, couronne grenat GR1", mapOf(
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet" to "#F5D4DE",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64")),
            v("ROSE_A-47NP", "47NP pétales nacrés unis, lobes en dégradé, couronne prune-aubergine LA5", mapOf(
                "lancet2.inner" to "#85165C",
                "lancet2.inner#g00" to "#85165C",
                "lancet2.inner#g01" to "#85165C",
                "lancet2.inner#g02" to "#85165C",
                "lancet2.inner#g03" to "#85165C",
                "lancet2.inner#g04" to "#85165C",
                "lancet2.inner#g05" to "#85165C",
                "lancet2.inner#g06" to "#85165C",
                "lancet2.inner#g07" to "#85165C",
                "lancet2.inner#g08" to "#85165C",
                "lancet2.inner#g09" to "#85165C",
                "lancet2.inner#g10" to "#85165C",
                "lancet2.inner#g11" to "#85165C",
                "lancet2.middle" to "#731152",
                "lancet2.middle#g00" to "#731152",
                "lancet2.middle#g01" to "#731152",
                "lancet2.middle#g02" to "#731152",
                "lancet2.middle#g03" to "#731152",
                "lancet2.middle#g04" to "#731152",
                "lancet2.middle#g05" to "#731152",
                "lancet2.middle#g06" to "#731152",
                "lancet2.middle#g07" to "#731152",
                "lancet2.middle#g08" to "#731152",
                "lancet2.middle#g09" to "#731152",
                "lancet2.middle#g10" to "#731152",
                "lancet2.middle#g11" to "#731152",
                "lancet2.head" to "#620D48",
                "lancet2.head#g00" to "#620D48",
                "lancet2.head#g01" to "#620D48",
                "lancet2.head#g02" to "#620D48",
                "lancet2.head#g03" to "#620D48",
                "lancet2.head#g04" to "#620D48",
                "lancet2.head#g05" to "#620D48",
                "lancet2.head#g06" to "#620D48",
                "lancet2.head#g07" to "#620D48",
                "lancet2.head#g08" to "#620D48",
                "lancet2.head#g09" to "#620D48",
                "lancet2.head#g10" to "#620D48",
                "lancet2.head#g11" to "#620D48",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39",
                "oc_lancet" to "#F5D4DE",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64")),
            v("ROSE_A-47NH", "47NH pétales nacrés unis, lobes en dégradé, couronne grenat-prune 350°", mapOf(
                "lancet2.inner" to "#890E58",
                "lancet2.inner#g00" to "#890E58",
                "lancet2.inner#g01" to "#890E58",
                "lancet2.inner#g02" to "#890E58",
                "lancet2.inner#g03" to "#890E58",
                "lancet2.inner#g04" to "#890E58",
                "lancet2.inner#g05" to "#890E58",
                "lancet2.inner#g06" to "#890E58",
                "lancet2.inner#g07" to "#890E58",
                "lancet2.inner#g08" to "#890E58",
                "lancet2.inner#g09" to "#890E58",
                "lancet2.inner#g10" to "#890E58",
                "lancet2.inner#g11" to "#890E58",
                "lancet2.middle" to "#7B0A50",
                "lancet2.middle#g00" to "#7B0A50",
                "lancet2.middle#g01" to "#7B0A50",
                "lancet2.middle#g02" to "#7B0A50",
                "lancet2.middle#g03" to "#7B0A50",
                "lancet2.middle#g04" to "#7B0A50",
                "lancet2.middle#g05" to "#7B0A50",
                "lancet2.middle#g06" to "#7B0A50",
                "lancet2.middle#g07" to "#7B0A50",
                "lancet2.middle#g08" to "#7B0A50",
                "lancet2.middle#g09" to "#7B0A50",
                "lancet2.middle#g10" to "#7B0A50",
                "lancet2.middle#g11" to "#7B0A50",
                "lancet2.head" to "#6E0649",
                "lancet2.head#g00" to "#6E0649",
                "lancet2.head#g01" to "#6E0649",
                "lancet2.head#g02" to "#6E0649",
                "lancet2.head#g03" to "#6E0649",
                "lancet2.head#g04" to "#6E0649",
                "lancet2.head#g05" to "#6E0649",
                "lancet2.head#g06" to "#6E0649",
                "lancet2.head#g07" to "#6E0649",
                "lancet2.head#g08" to "#6E0649",
                "lancet2.head#g09" to "#6E0649",
                "lancet2.head#g10" to "#6E0649",
                "lancet2.head#g11" to "#6E0649",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet" to "#F5D4DE",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64")),
            v("ROSE_A-47NS", "47NS pétales nacrés unis, lobes en dégradé, couronne prune assouplie", mapOf(
                "lancet2.inner" to "#942B6B",
                "lancet2.inner#g00" to "#942B6B",
                "lancet2.inner#g01" to "#942B6B",
                "lancet2.inner#g02" to "#942B6B",
                "lancet2.inner#g03" to "#942B6B",
                "lancet2.inner#g04" to "#942B6B",
                "lancet2.inner#g05" to "#942B6B",
                "lancet2.inner#g06" to "#942B6B",
                "lancet2.inner#g07" to "#942B6B",
                "lancet2.inner#g08" to "#942B6B",
                "lancet2.inner#g09" to "#942B6B",
                "lancet2.inner#g10" to "#942B6B",
                "lancet2.inner#g11" to "#942B6B",
                "lancet2.middle" to "#842261",
                "lancet2.middle#g00" to "#842261",
                "lancet2.middle#g01" to "#842261",
                "lancet2.middle#g02" to "#842261",
                "lancet2.middle#g03" to "#842261",
                "lancet2.middle#g04" to "#842261",
                "lancet2.middle#g05" to "#842261",
                "lancet2.middle#g06" to "#842261",
                "lancet2.middle#g07" to "#842261",
                "lancet2.middle#g08" to "#842261",
                "lancet2.middle#g09" to "#842261",
                "lancet2.middle#g10" to "#842261",
                "lancet2.middle#g11" to "#842261",
                "lancet2.head" to "#751956",
                "lancet2.head#g00" to "#751956",
                "lancet2.head#g01" to "#751956",
                "lancet2.head#g02" to "#751956",
                "lancet2.head#g03" to "#751956",
                "lancet2.head#g04" to "#751956",
                "lancet2.head#g05" to "#751956",
                "lancet2.head#g06" to "#751956",
                "lancet2.head#g07" to "#751956",
                "lancet2.head#g08" to "#751956",
                "lancet2.head#g09" to "#751956",
                "lancet2.head#g10" to "#751956",
                "lancet2.head#g11" to "#751956",
                "spandrel2" to "#4E1741",
                "spandrel2#odd" to "#4E1741",
                "oc_lancet" to "#F5D4DE",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64")),
        )
    }

    /** Étape 48 (7 déc. 2026). Laetitia retient l'intérieur V de l'étape 47
     *  (pétales et lobes en dégradé vertical) mais le trouve monotone : les
     *  grands écoinçons entre les lobes (spandrel1.outer, jusqu'ici dans le
     *  dégradé clair des petites lancettes) passent dans une teinte de
     *  transition entre le cœur rose lumineux et la couronne sombre.
     *  F framboise #C33E64 (0,56) ; R framboise profond #AE205B (0,50) ;
     *  D dégradé vertical #C33E64 (haut) → #950956 (bas). Couronnes G, P, H,
     *  S de l'étape 47. Base 47V*. */
    val ROSE_ABX_PISTES_48: List<Triple<String, String, RosacePalette>> by lazy {
        val p2b = ROSE_ABX_PISTES_45.first { it.first == "ROSE_A-45P2b-lobes-laetare-couronne-grenat" }.third
        val base = p2b.overrides.filterKeys { !it.startsWith("oc_lancet") && !it.startsWith("arch_spandrel") }
        fun v(code: String, nom: String, mm: Map<String, String>) = Triple(code, "A",
            p2b.copy(name = "Rose Laetare — A-$nom (étape 48)", overrides = base + mm.mapValues { c(it.value) }))
        listOf(
            v("ROSE_A-48FG", "48FG pétales et lobes en dégradé (V), écoinçons framboise #C33E64, couronne grenat GR1", mapOf(
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#C33E64",
                "spandrel1.outer#g00" to "#C33E64",
                "spandrel1.outer#g01" to "#C33E64",
                "spandrel1.outer#g02" to "#C33E64",
                "spandrel1.outer#g03" to "#C33E64",
                "spandrel1.outer#g04" to "#C33E64",
                "spandrel1.outer#g05" to "#C33E64",
                "spandrel1.outer#g06" to "#C33E64",
                "spandrel1.outer#g07" to "#C33E64",
                "spandrel1.outer#g08" to "#C33E64",
                "spandrel1.outer#g09" to "#C33E64",
                "spandrel1.outer#g10" to "#C33E64",
                "spandrel1.outer#g11" to "#C33E64",
                "spandrel1.outer#g12" to "#C33E64",
                "spandrel1.outer#g13" to "#C33E64",
                "spandrel1.outer#g14" to "#C33E64",
                "spandrel1.outer#g15" to "#C33E64",
                "spandrel1.outer#g16" to "#C33E64",
                "spandrel1.outer#g17" to "#C33E64",
                "spandrel1.outer#g18" to "#C33E64",
                "spandrel1.outer#g19" to "#C33E64",
                "spandrel1.outer#g20" to "#C33E64",
                "spandrel1.outer#g21" to "#C33E64",
                "spandrel1.outer#g22" to "#C33E64",
                "spandrel1.outer#g23" to "#C33E64")),
            v("ROSE_A-48FP", "48FP pétales et lobes en dégradé (V), écoinçons framboise #C33E64, couronne prune-aubergine LA5", mapOf(
                "lancet2.inner" to "#85165C",
                "lancet2.inner#g00" to "#85165C",
                "lancet2.inner#g01" to "#85165C",
                "lancet2.inner#g02" to "#85165C",
                "lancet2.inner#g03" to "#85165C",
                "lancet2.inner#g04" to "#85165C",
                "lancet2.inner#g05" to "#85165C",
                "lancet2.inner#g06" to "#85165C",
                "lancet2.inner#g07" to "#85165C",
                "lancet2.inner#g08" to "#85165C",
                "lancet2.inner#g09" to "#85165C",
                "lancet2.inner#g10" to "#85165C",
                "lancet2.inner#g11" to "#85165C",
                "lancet2.middle" to "#731152",
                "lancet2.middle#g00" to "#731152",
                "lancet2.middle#g01" to "#731152",
                "lancet2.middle#g02" to "#731152",
                "lancet2.middle#g03" to "#731152",
                "lancet2.middle#g04" to "#731152",
                "lancet2.middle#g05" to "#731152",
                "lancet2.middle#g06" to "#731152",
                "lancet2.middle#g07" to "#731152",
                "lancet2.middle#g08" to "#731152",
                "lancet2.middle#g09" to "#731152",
                "lancet2.middle#g10" to "#731152",
                "lancet2.middle#g11" to "#731152",
                "lancet2.head" to "#620D48",
                "lancet2.head#g00" to "#620D48",
                "lancet2.head#g01" to "#620D48",
                "lancet2.head#g02" to "#620D48",
                "lancet2.head#g03" to "#620D48",
                "lancet2.head#g04" to "#620D48",
                "lancet2.head#g05" to "#620D48",
                "lancet2.head#g06" to "#620D48",
                "lancet2.head#g07" to "#620D48",
                "lancet2.head#g08" to "#620D48",
                "lancet2.head#g09" to "#620D48",
                "lancet2.head#g10" to "#620D48",
                "lancet2.head#g11" to "#620D48",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#C33E64",
                "spandrel1.outer#g00" to "#C33E64",
                "spandrel1.outer#g01" to "#C33E64",
                "spandrel1.outer#g02" to "#C33E64",
                "spandrel1.outer#g03" to "#C33E64",
                "spandrel1.outer#g04" to "#C33E64",
                "spandrel1.outer#g05" to "#C33E64",
                "spandrel1.outer#g06" to "#C33E64",
                "spandrel1.outer#g07" to "#C33E64",
                "spandrel1.outer#g08" to "#C33E64",
                "spandrel1.outer#g09" to "#C33E64",
                "spandrel1.outer#g10" to "#C33E64",
                "spandrel1.outer#g11" to "#C33E64",
                "spandrel1.outer#g12" to "#C33E64",
                "spandrel1.outer#g13" to "#C33E64",
                "spandrel1.outer#g14" to "#C33E64",
                "spandrel1.outer#g15" to "#C33E64",
                "spandrel1.outer#g16" to "#C33E64",
                "spandrel1.outer#g17" to "#C33E64",
                "spandrel1.outer#g18" to "#C33E64",
                "spandrel1.outer#g19" to "#C33E64",
                "spandrel1.outer#g20" to "#C33E64",
                "spandrel1.outer#g21" to "#C33E64",
                "spandrel1.outer#g22" to "#C33E64",
                "spandrel1.outer#g23" to "#C33E64")),
            v("ROSE_A-48FH", "48FH pétales et lobes en dégradé (V), écoinçons framboise #C33E64, couronne grenat-prune 350°", mapOf(
                "lancet2.inner" to "#890E58",
                "lancet2.inner#g00" to "#890E58",
                "lancet2.inner#g01" to "#890E58",
                "lancet2.inner#g02" to "#890E58",
                "lancet2.inner#g03" to "#890E58",
                "lancet2.inner#g04" to "#890E58",
                "lancet2.inner#g05" to "#890E58",
                "lancet2.inner#g06" to "#890E58",
                "lancet2.inner#g07" to "#890E58",
                "lancet2.inner#g08" to "#890E58",
                "lancet2.inner#g09" to "#890E58",
                "lancet2.inner#g10" to "#890E58",
                "lancet2.inner#g11" to "#890E58",
                "lancet2.middle" to "#7B0A50",
                "lancet2.middle#g00" to "#7B0A50",
                "lancet2.middle#g01" to "#7B0A50",
                "lancet2.middle#g02" to "#7B0A50",
                "lancet2.middle#g03" to "#7B0A50",
                "lancet2.middle#g04" to "#7B0A50",
                "lancet2.middle#g05" to "#7B0A50",
                "lancet2.middle#g06" to "#7B0A50",
                "lancet2.middle#g07" to "#7B0A50",
                "lancet2.middle#g08" to "#7B0A50",
                "lancet2.middle#g09" to "#7B0A50",
                "lancet2.middle#g10" to "#7B0A50",
                "lancet2.middle#g11" to "#7B0A50",
                "lancet2.head" to "#6E0649",
                "lancet2.head#g00" to "#6E0649",
                "lancet2.head#g01" to "#6E0649",
                "lancet2.head#g02" to "#6E0649",
                "lancet2.head#g03" to "#6E0649",
                "lancet2.head#g04" to "#6E0649",
                "lancet2.head#g05" to "#6E0649",
                "lancet2.head#g06" to "#6E0649",
                "lancet2.head#g07" to "#6E0649",
                "lancet2.head#g08" to "#6E0649",
                "lancet2.head#g09" to "#6E0649",
                "lancet2.head#g10" to "#6E0649",
                "lancet2.head#g11" to "#6E0649",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#C33E64",
                "spandrel1.outer#g00" to "#C33E64",
                "spandrel1.outer#g01" to "#C33E64",
                "spandrel1.outer#g02" to "#C33E64",
                "spandrel1.outer#g03" to "#C33E64",
                "spandrel1.outer#g04" to "#C33E64",
                "spandrel1.outer#g05" to "#C33E64",
                "spandrel1.outer#g06" to "#C33E64",
                "spandrel1.outer#g07" to "#C33E64",
                "spandrel1.outer#g08" to "#C33E64",
                "spandrel1.outer#g09" to "#C33E64",
                "spandrel1.outer#g10" to "#C33E64",
                "spandrel1.outer#g11" to "#C33E64",
                "spandrel1.outer#g12" to "#C33E64",
                "spandrel1.outer#g13" to "#C33E64",
                "spandrel1.outer#g14" to "#C33E64",
                "spandrel1.outer#g15" to "#C33E64",
                "spandrel1.outer#g16" to "#C33E64",
                "spandrel1.outer#g17" to "#C33E64",
                "spandrel1.outer#g18" to "#C33E64",
                "spandrel1.outer#g19" to "#C33E64",
                "spandrel1.outer#g20" to "#C33E64",
                "spandrel1.outer#g21" to "#C33E64",
                "spandrel1.outer#g22" to "#C33E64",
                "spandrel1.outer#g23" to "#C33E64")),
            v("ROSE_A-48FS", "48FS pétales et lobes en dégradé (V), écoinçons framboise #C33E64, couronne prune assouplie", mapOf(
                "lancet2.inner" to "#942B6B",
                "lancet2.inner#g00" to "#942B6B",
                "lancet2.inner#g01" to "#942B6B",
                "lancet2.inner#g02" to "#942B6B",
                "lancet2.inner#g03" to "#942B6B",
                "lancet2.inner#g04" to "#942B6B",
                "lancet2.inner#g05" to "#942B6B",
                "lancet2.inner#g06" to "#942B6B",
                "lancet2.inner#g07" to "#942B6B",
                "lancet2.inner#g08" to "#942B6B",
                "lancet2.inner#g09" to "#942B6B",
                "lancet2.inner#g10" to "#942B6B",
                "lancet2.inner#g11" to "#942B6B",
                "lancet2.middle" to "#842261",
                "lancet2.middle#g00" to "#842261",
                "lancet2.middle#g01" to "#842261",
                "lancet2.middle#g02" to "#842261",
                "lancet2.middle#g03" to "#842261",
                "lancet2.middle#g04" to "#842261",
                "lancet2.middle#g05" to "#842261",
                "lancet2.middle#g06" to "#842261",
                "lancet2.middle#g07" to "#842261",
                "lancet2.middle#g08" to "#842261",
                "lancet2.middle#g09" to "#842261",
                "lancet2.middle#g10" to "#842261",
                "lancet2.middle#g11" to "#842261",
                "lancet2.head" to "#751956",
                "lancet2.head#g00" to "#751956",
                "lancet2.head#g01" to "#751956",
                "lancet2.head#g02" to "#751956",
                "lancet2.head#g03" to "#751956",
                "lancet2.head#g04" to "#751956",
                "lancet2.head#g05" to "#751956",
                "lancet2.head#g06" to "#751956",
                "lancet2.head#g07" to "#751956",
                "lancet2.head#g08" to "#751956",
                "lancet2.head#g09" to "#751956",
                "lancet2.head#g10" to "#751956",
                "lancet2.head#g11" to "#751956",
                "spandrel2" to "#4E1741",
                "spandrel2#odd" to "#4E1741",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#C33E64",
                "spandrel1.outer#g00" to "#C33E64",
                "spandrel1.outer#g01" to "#C33E64",
                "spandrel1.outer#g02" to "#C33E64",
                "spandrel1.outer#g03" to "#C33E64",
                "spandrel1.outer#g04" to "#C33E64",
                "spandrel1.outer#g05" to "#C33E64",
                "spandrel1.outer#g06" to "#C33E64",
                "spandrel1.outer#g07" to "#C33E64",
                "spandrel1.outer#g08" to "#C33E64",
                "spandrel1.outer#g09" to "#C33E64",
                "spandrel1.outer#g10" to "#C33E64",
                "spandrel1.outer#g11" to "#C33E64",
                "spandrel1.outer#g12" to "#C33E64",
                "spandrel1.outer#g13" to "#C33E64",
                "spandrel1.outer#g14" to "#C33E64",
                "spandrel1.outer#g15" to "#C33E64",
                "spandrel1.outer#g16" to "#C33E64",
                "spandrel1.outer#g17" to "#C33E64",
                "spandrel1.outer#g18" to "#C33E64",
                "spandrel1.outer#g19" to "#C33E64",
                "spandrel1.outer#g20" to "#C33E64",
                "spandrel1.outer#g21" to "#C33E64",
                "spandrel1.outer#g22" to "#C33E64",
                "spandrel1.outer#g23" to "#C33E64")),
            v("ROSE_A-48RG", "48RG pétales et lobes en dégradé (V), écoinçons framboise profond #AE205B, couronne grenat GR1", mapOf(
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#AE205B",
                "spandrel1.outer#g00" to "#AE205B",
                "spandrel1.outer#g01" to "#AE205B",
                "spandrel1.outer#g02" to "#AE205B",
                "spandrel1.outer#g03" to "#AE205B",
                "spandrel1.outer#g04" to "#AE205B",
                "spandrel1.outer#g05" to "#AE205B",
                "spandrel1.outer#g06" to "#AE205B",
                "spandrel1.outer#g07" to "#AE205B",
                "spandrel1.outer#g08" to "#AE205B",
                "spandrel1.outer#g09" to "#AE205B",
                "spandrel1.outer#g10" to "#AE205B",
                "spandrel1.outer#g11" to "#AE205B",
                "spandrel1.outer#g12" to "#AE205B",
                "spandrel1.outer#g13" to "#AE205B",
                "spandrel1.outer#g14" to "#AE205B",
                "spandrel1.outer#g15" to "#AE205B",
                "spandrel1.outer#g16" to "#AE205B",
                "spandrel1.outer#g17" to "#AE205B",
                "spandrel1.outer#g18" to "#AE205B",
                "spandrel1.outer#g19" to "#AE205B",
                "spandrel1.outer#g20" to "#AE205B",
                "spandrel1.outer#g21" to "#AE205B",
                "spandrel1.outer#g22" to "#AE205B",
                "spandrel1.outer#g23" to "#AE205B")),
            v("ROSE_A-48RP", "48RP pétales et lobes en dégradé (V), écoinçons framboise profond #AE205B, couronne prune-aubergine LA5", mapOf(
                "lancet2.inner" to "#85165C",
                "lancet2.inner#g00" to "#85165C",
                "lancet2.inner#g01" to "#85165C",
                "lancet2.inner#g02" to "#85165C",
                "lancet2.inner#g03" to "#85165C",
                "lancet2.inner#g04" to "#85165C",
                "lancet2.inner#g05" to "#85165C",
                "lancet2.inner#g06" to "#85165C",
                "lancet2.inner#g07" to "#85165C",
                "lancet2.inner#g08" to "#85165C",
                "lancet2.inner#g09" to "#85165C",
                "lancet2.inner#g10" to "#85165C",
                "lancet2.inner#g11" to "#85165C",
                "lancet2.middle" to "#731152",
                "lancet2.middle#g00" to "#731152",
                "lancet2.middle#g01" to "#731152",
                "lancet2.middle#g02" to "#731152",
                "lancet2.middle#g03" to "#731152",
                "lancet2.middle#g04" to "#731152",
                "lancet2.middle#g05" to "#731152",
                "lancet2.middle#g06" to "#731152",
                "lancet2.middle#g07" to "#731152",
                "lancet2.middle#g08" to "#731152",
                "lancet2.middle#g09" to "#731152",
                "lancet2.middle#g10" to "#731152",
                "lancet2.middle#g11" to "#731152",
                "lancet2.head" to "#620D48",
                "lancet2.head#g00" to "#620D48",
                "lancet2.head#g01" to "#620D48",
                "lancet2.head#g02" to "#620D48",
                "lancet2.head#g03" to "#620D48",
                "lancet2.head#g04" to "#620D48",
                "lancet2.head#g05" to "#620D48",
                "lancet2.head#g06" to "#620D48",
                "lancet2.head#g07" to "#620D48",
                "lancet2.head#g08" to "#620D48",
                "lancet2.head#g09" to "#620D48",
                "lancet2.head#g10" to "#620D48",
                "lancet2.head#g11" to "#620D48",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#AE205B",
                "spandrel1.outer#g00" to "#AE205B",
                "spandrel1.outer#g01" to "#AE205B",
                "spandrel1.outer#g02" to "#AE205B",
                "spandrel1.outer#g03" to "#AE205B",
                "spandrel1.outer#g04" to "#AE205B",
                "spandrel1.outer#g05" to "#AE205B",
                "spandrel1.outer#g06" to "#AE205B",
                "spandrel1.outer#g07" to "#AE205B",
                "spandrel1.outer#g08" to "#AE205B",
                "spandrel1.outer#g09" to "#AE205B",
                "spandrel1.outer#g10" to "#AE205B",
                "spandrel1.outer#g11" to "#AE205B",
                "spandrel1.outer#g12" to "#AE205B",
                "spandrel1.outer#g13" to "#AE205B",
                "spandrel1.outer#g14" to "#AE205B",
                "spandrel1.outer#g15" to "#AE205B",
                "spandrel1.outer#g16" to "#AE205B",
                "spandrel1.outer#g17" to "#AE205B",
                "spandrel1.outer#g18" to "#AE205B",
                "spandrel1.outer#g19" to "#AE205B",
                "spandrel1.outer#g20" to "#AE205B",
                "spandrel1.outer#g21" to "#AE205B",
                "spandrel1.outer#g22" to "#AE205B",
                "spandrel1.outer#g23" to "#AE205B")),
            v("ROSE_A-48RH", "48RH pétales et lobes en dégradé (V), écoinçons framboise profond #AE205B, couronne grenat-prune 350°", mapOf(
                "lancet2.inner" to "#890E58",
                "lancet2.inner#g00" to "#890E58",
                "lancet2.inner#g01" to "#890E58",
                "lancet2.inner#g02" to "#890E58",
                "lancet2.inner#g03" to "#890E58",
                "lancet2.inner#g04" to "#890E58",
                "lancet2.inner#g05" to "#890E58",
                "lancet2.inner#g06" to "#890E58",
                "lancet2.inner#g07" to "#890E58",
                "lancet2.inner#g08" to "#890E58",
                "lancet2.inner#g09" to "#890E58",
                "lancet2.inner#g10" to "#890E58",
                "lancet2.inner#g11" to "#890E58",
                "lancet2.middle" to "#7B0A50",
                "lancet2.middle#g00" to "#7B0A50",
                "lancet2.middle#g01" to "#7B0A50",
                "lancet2.middle#g02" to "#7B0A50",
                "lancet2.middle#g03" to "#7B0A50",
                "lancet2.middle#g04" to "#7B0A50",
                "lancet2.middle#g05" to "#7B0A50",
                "lancet2.middle#g06" to "#7B0A50",
                "lancet2.middle#g07" to "#7B0A50",
                "lancet2.middle#g08" to "#7B0A50",
                "lancet2.middle#g09" to "#7B0A50",
                "lancet2.middle#g10" to "#7B0A50",
                "lancet2.middle#g11" to "#7B0A50",
                "lancet2.head" to "#6E0649",
                "lancet2.head#g00" to "#6E0649",
                "lancet2.head#g01" to "#6E0649",
                "lancet2.head#g02" to "#6E0649",
                "lancet2.head#g03" to "#6E0649",
                "lancet2.head#g04" to "#6E0649",
                "lancet2.head#g05" to "#6E0649",
                "lancet2.head#g06" to "#6E0649",
                "lancet2.head#g07" to "#6E0649",
                "lancet2.head#g08" to "#6E0649",
                "lancet2.head#g09" to "#6E0649",
                "lancet2.head#g10" to "#6E0649",
                "lancet2.head#g11" to "#6E0649",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#AE205B",
                "spandrel1.outer#g00" to "#AE205B",
                "spandrel1.outer#g01" to "#AE205B",
                "spandrel1.outer#g02" to "#AE205B",
                "spandrel1.outer#g03" to "#AE205B",
                "spandrel1.outer#g04" to "#AE205B",
                "spandrel1.outer#g05" to "#AE205B",
                "spandrel1.outer#g06" to "#AE205B",
                "spandrel1.outer#g07" to "#AE205B",
                "spandrel1.outer#g08" to "#AE205B",
                "spandrel1.outer#g09" to "#AE205B",
                "spandrel1.outer#g10" to "#AE205B",
                "spandrel1.outer#g11" to "#AE205B",
                "spandrel1.outer#g12" to "#AE205B",
                "spandrel1.outer#g13" to "#AE205B",
                "spandrel1.outer#g14" to "#AE205B",
                "spandrel1.outer#g15" to "#AE205B",
                "spandrel1.outer#g16" to "#AE205B",
                "spandrel1.outer#g17" to "#AE205B",
                "spandrel1.outer#g18" to "#AE205B",
                "spandrel1.outer#g19" to "#AE205B",
                "spandrel1.outer#g20" to "#AE205B",
                "spandrel1.outer#g21" to "#AE205B",
                "spandrel1.outer#g22" to "#AE205B",
                "spandrel1.outer#g23" to "#AE205B")),
            v("ROSE_A-48RS", "48RS pétales et lobes en dégradé (V), écoinçons framboise profond #AE205B, couronne prune assouplie", mapOf(
                "lancet2.inner" to "#942B6B",
                "lancet2.inner#g00" to "#942B6B",
                "lancet2.inner#g01" to "#942B6B",
                "lancet2.inner#g02" to "#942B6B",
                "lancet2.inner#g03" to "#942B6B",
                "lancet2.inner#g04" to "#942B6B",
                "lancet2.inner#g05" to "#942B6B",
                "lancet2.inner#g06" to "#942B6B",
                "lancet2.inner#g07" to "#942B6B",
                "lancet2.inner#g08" to "#942B6B",
                "lancet2.inner#g09" to "#942B6B",
                "lancet2.inner#g10" to "#942B6B",
                "lancet2.inner#g11" to "#942B6B",
                "lancet2.middle" to "#842261",
                "lancet2.middle#g00" to "#842261",
                "lancet2.middle#g01" to "#842261",
                "lancet2.middle#g02" to "#842261",
                "lancet2.middle#g03" to "#842261",
                "lancet2.middle#g04" to "#842261",
                "lancet2.middle#g05" to "#842261",
                "lancet2.middle#g06" to "#842261",
                "lancet2.middle#g07" to "#842261",
                "lancet2.middle#g08" to "#842261",
                "lancet2.middle#g09" to "#842261",
                "lancet2.middle#g10" to "#842261",
                "lancet2.middle#g11" to "#842261",
                "lancet2.head" to "#751956",
                "lancet2.head#g00" to "#751956",
                "lancet2.head#g01" to "#751956",
                "lancet2.head#g02" to "#751956",
                "lancet2.head#g03" to "#751956",
                "lancet2.head#g04" to "#751956",
                "lancet2.head#g05" to "#751956",
                "lancet2.head#g06" to "#751956",
                "lancet2.head#g07" to "#751956",
                "lancet2.head#g08" to "#751956",
                "lancet2.head#g09" to "#751956",
                "lancet2.head#g10" to "#751956",
                "lancet2.head#g11" to "#751956",
                "spandrel2" to "#4E1741",
                "spandrel2#odd" to "#4E1741",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#AE205B",
                "spandrel1.outer#g00" to "#AE205B",
                "spandrel1.outer#g01" to "#AE205B",
                "spandrel1.outer#g02" to "#AE205B",
                "spandrel1.outer#g03" to "#AE205B",
                "spandrel1.outer#g04" to "#AE205B",
                "spandrel1.outer#g05" to "#AE205B",
                "spandrel1.outer#g06" to "#AE205B",
                "spandrel1.outer#g07" to "#AE205B",
                "spandrel1.outer#g08" to "#AE205B",
                "spandrel1.outer#g09" to "#AE205B",
                "spandrel1.outer#g10" to "#AE205B",
                "spandrel1.outer#g11" to "#AE205B",
                "spandrel1.outer#g12" to "#AE205B",
                "spandrel1.outer#g13" to "#AE205B",
                "spandrel1.outer#g14" to "#AE205B",
                "spandrel1.outer#g15" to "#AE205B",
                "spandrel1.outer#g16" to "#AE205B",
                "spandrel1.outer#g17" to "#AE205B",
                "spandrel1.outer#g18" to "#AE205B",
                "spandrel1.outer#g19" to "#AE205B",
                "spandrel1.outer#g20" to "#AE205B",
                "spandrel1.outer#g21" to "#AE205B",
                "spandrel1.outer#g22" to "#AE205B",
                "spandrel1.outer#g23" to "#AE205B")),
            v("ROSE_A-48DG", "48DG pétales et lobes en dégradé (V), écoinçons en dégradé #C33E64 (haut) → #950956 (bas), couronne grenat GR1", mapOf(
                "lancet2.inner" to "#8C0550",
                "lancet2.inner#g00" to "#8C0550",
                "lancet2.inner#g01" to "#8C0550",
                "lancet2.inner#g02" to "#8C0550",
                "lancet2.inner#g03" to "#8C0550",
                "lancet2.inner#g04" to "#8C0550",
                "lancet2.inner#g05" to "#8C0550",
                "lancet2.inner#g06" to "#8C0550",
                "lancet2.inner#g07" to "#8C0550",
                "lancet2.inner#g08" to "#8C0550",
                "lancet2.inner#g09" to "#8C0550",
                "lancet2.inner#g10" to "#8C0550",
                "lancet2.inner#g11" to "#8C0550",
                "lancet2.middle" to "#7F0448",
                "lancet2.middle#g00" to "#7F0448",
                "lancet2.middle#g01" to "#7F0448",
                "lancet2.middle#g02" to "#7F0448",
                "lancet2.middle#g03" to "#7F0448",
                "lancet2.middle#g04" to "#7F0448",
                "lancet2.middle#g05" to "#7F0448",
                "lancet2.middle#g06" to "#7F0448",
                "lancet2.middle#g07" to "#7F0448",
                "lancet2.middle#g08" to "#7F0448",
                "lancet2.middle#g09" to "#7F0448",
                "lancet2.middle#g10" to "#7F0448",
                "lancet2.middle#g11" to "#7F0448",
                "lancet2.head" to "#71033F",
                "lancet2.head#g00" to "#71033F",
                "lancet2.head#g01" to "#71033F",
                "lancet2.head#g02" to "#71033F",
                "lancet2.head#g03" to "#71033F",
                "lancet2.head#g04" to "#71033F",
                "lancet2.head#g05" to "#71033F",
                "lancet2.head#g06" to "#71033F",
                "lancet2.head#g07" to "#71033F",
                "lancet2.head#g08" to "#71033F",
                "lancet2.head#g09" to "#71033F",
                "lancet2.head#g10" to "#71033F",
                "lancet2.head#g11" to "#71033F",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#C33E64",
                "spandrel1.outer#g00" to "#C33E64",
                "spandrel1.outer#g01" to "#BF3A63",
                "spandrel1.outer#g02" to "#BB3662",
                "spandrel1.outer#g03" to "#B63260",
                "spandrel1.outer#g04" to "#B22E5F",
                "spandrel1.outer#g05" to "#AE2A5E",
                "spandrel1.outer#g06" to "#AA265D",
                "spandrel1.outer#g07" to "#A6215B",
                "spandrel1.outer#g08" to "#A11C5A",
                "spandrel1.outer#g09" to "#9D1759",
                "spandrel1.outer#g10" to "#991157",
                "spandrel1.outer#g11" to "#950956",
                "spandrel1.outer#g12" to "#950956",
                "spandrel1.outer#g13" to "#950956",
                "spandrel1.outer#g14" to "#950956",
                "spandrel1.outer#g15" to "#950956",
                "spandrel1.outer#g16" to "#950956",
                "spandrel1.outer#g17" to "#950956",
                "spandrel1.outer#g18" to "#950956",
                "spandrel1.outer#g19" to "#950956",
                "spandrel1.outer#g20" to "#950956",
                "spandrel1.outer#g21" to "#950956",
                "spandrel1.outer#g22" to "#950956",
                "spandrel1.outer#g23" to "#950956")),
            v("ROSE_A-48DP", "48DP pétales et lobes en dégradé (V), écoinçons en dégradé #C33E64 (haut) → #950956 (bas), couronne prune-aubergine LA5", mapOf(
                "lancet2.inner" to "#85165C",
                "lancet2.inner#g00" to "#85165C",
                "lancet2.inner#g01" to "#85165C",
                "lancet2.inner#g02" to "#85165C",
                "lancet2.inner#g03" to "#85165C",
                "lancet2.inner#g04" to "#85165C",
                "lancet2.inner#g05" to "#85165C",
                "lancet2.inner#g06" to "#85165C",
                "lancet2.inner#g07" to "#85165C",
                "lancet2.inner#g08" to "#85165C",
                "lancet2.inner#g09" to "#85165C",
                "lancet2.inner#g10" to "#85165C",
                "lancet2.inner#g11" to "#85165C",
                "lancet2.middle" to "#731152",
                "lancet2.middle#g00" to "#731152",
                "lancet2.middle#g01" to "#731152",
                "lancet2.middle#g02" to "#731152",
                "lancet2.middle#g03" to "#731152",
                "lancet2.middle#g04" to "#731152",
                "lancet2.middle#g05" to "#731152",
                "lancet2.middle#g06" to "#731152",
                "lancet2.middle#g07" to "#731152",
                "lancet2.middle#g08" to "#731152",
                "lancet2.middle#g09" to "#731152",
                "lancet2.middle#g10" to "#731152",
                "lancet2.middle#g11" to "#731152",
                "lancet2.head" to "#620D48",
                "lancet2.head#g00" to "#620D48",
                "lancet2.head#g01" to "#620D48",
                "lancet2.head#g02" to "#620D48",
                "lancet2.head#g03" to "#620D48",
                "lancet2.head#g04" to "#620D48",
                "lancet2.head#g05" to "#620D48",
                "lancet2.head#g06" to "#620D48",
                "lancet2.head#g07" to "#620D48",
                "lancet2.head#g08" to "#620D48",
                "lancet2.head#g09" to "#620D48",
                "lancet2.head#g10" to "#620D48",
                "lancet2.head#g11" to "#620D48",
                "spandrel2" to "#410C39",
                "spandrel2#odd" to "#410C39",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#C33E64",
                "spandrel1.outer#g00" to "#C33E64",
                "spandrel1.outer#g01" to "#BF3A63",
                "spandrel1.outer#g02" to "#BB3662",
                "spandrel1.outer#g03" to "#B63260",
                "spandrel1.outer#g04" to "#B22E5F",
                "spandrel1.outer#g05" to "#AE2A5E",
                "spandrel1.outer#g06" to "#AA265D",
                "spandrel1.outer#g07" to "#A6215B",
                "spandrel1.outer#g08" to "#A11C5A",
                "spandrel1.outer#g09" to "#9D1759",
                "spandrel1.outer#g10" to "#991157",
                "spandrel1.outer#g11" to "#950956",
                "spandrel1.outer#g12" to "#950956",
                "spandrel1.outer#g13" to "#950956",
                "spandrel1.outer#g14" to "#950956",
                "spandrel1.outer#g15" to "#950956",
                "spandrel1.outer#g16" to "#950956",
                "spandrel1.outer#g17" to "#950956",
                "spandrel1.outer#g18" to "#950956",
                "spandrel1.outer#g19" to "#950956",
                "spandrel1.outer#g20" to "#950956",
                "spandrel1.outer#g21" to "#950956",
                "spandrel1.outer#g22" to "#950956",
                "spandrel1.outer#g23" to "#950956")),
            v("ROSE_A-48DH", "48DH pétales et lobes en dégradé (V), écoinçons en dégradé #C33E64 (haut) → #950956 (bas), couronne grenat-prune 350°", mapOf(
                "lancet2.inner" to "#890E58",
                "lancet2.inner#g00" to "#890E58",
                "lancet2.inner#g01" to "#890E58",
                "lancet2.inner#g02" to "#890E58",
                "lancet2.inner#g03" to "#890E58",
                "lancet2.inner#g04" to "#890E58",
                "lancet2.inner#g05" to "#890E58",
                "lancet2.inner#g06" to "#890E58",
                "lancet2.inner#g07" to "#890E58",
                "lancet2.inner#g08" to "#890E58",
                "lancet2.inner#g09" to "#890E58",
                "lancet2.inner#g10" to "#890E58",
                "lancet2.inner#g11" to "#890E58",
                "lancet2.middle" to "#7B0A50",
                "lancet2.middle#g00" to "#7B0A50",
                "lancet2.middle#g01" to "#7B0A50",
                "lancet2.middle#g02" to "#7B0A50",
                "lancet2.middle#g03" to "#7B0A50",
                "lancet2.middle#g04" to "#7B0A50",
                "lancet2.middle#g05" to "#7B0A50",
                "lancet2.middle#g06" to "#7B0A50",
                "lancet2.middle#g07" to "#7B0A50",
                "lancet2.middle#g08" to "#7B0A50",
                "lancet2.middle#g09" to "#7B0A50",
                "lancet2.middle#g10" to "#7B0A50",
                "lancet2.middle#g11" to "#7B0A50",
                "lancet2.head" to "#6E0649",
                "lancet2.head#g00" to "#6E0649",
                "lancet2.head#g01" to "#6E0649",
                "lancet2.head#g02" to "#6E0649",
                "lancet2.head#g03" to "#6E0649",
                "lancet2.head#g04" to "#6E0649",
                "lancet2.head#g05" to "#6E0649",
                "lancet2.head#g06" to "#6E0649",
                "lancet2.head#g07" to "#6E0649",
                "lancet2.head#g08" to "#6E0649",
                "lancet2.head#g09" to "#6E0649",
                "lancet2.head#g10" to "#6E0649",
                "lancet2.head#g11" to "#6E0649",
                "spandrel2" to "#4F0329",
                "spandrel2#odd" to "#4F0329",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#C33E64",
                "spandrel1.outer#g00" to "#C33E64",
                "spandrel1.outer#g01" to "#BF3A63",
                "spandrel1.outer#g02" to "#BB3662",
                "spandrel1.outer#g03" to "#B63260",
                "spandrel1.outer#g04" to "#B22E5F",
                "spandrel1.outer#g05" to "#AE2A5E",
                "spandrel1.outer#g06" to "#AA265D",
                "spandrel1.outer#g07" to "#A6215B",
                "spandrel1.outer#g08" to "#A11C5A",
                "spandrel1.outer#g09" to "#9D1759",
                "spandrel1.outer#g10" to "#991157",
                "spandrel1.outer#g11" to "#950956",
                "spandrel1.outer#g12" to "#950956",
                "spandrel1.outer#g13" to "#950956",
                "spandrel1.outer#g14" to "#950956",
                "spandrel1.outer#g15" to "#950956",
                "spandrel1.outer#g16" to "#950956",
                "spandrel1.outer#g17" to "#950956",
                "spandrel1.outer#g18" to "#950956",
                "spandrel1.outer#g19" to "#950956",
                "spandrel1.outer#g20" to "#950956",
                "spandrel1.outer#g21" to "#950956",
                "spandrel1.outer#g22" to "#950956",
                "spandrel1.outer#g23" to "#950956")),
            v("ROSE_A-48DS", "48DS pétales et lobes en dégradé (V), écoinçons en dégradé #C33E64 (haut) → #950956 (bas), couronne prune assouplie", mapOf(
                "lancet2.inner" to "#942B6B",
                "lancet2.inner#g00" to "#942B6B",
                "lancet2.inner#g01" to "#942B6B",
                "lancet2.inner#g02" to "#942B6B",
                "lancet2.inner#g03" to "#942B6B",
                "lancet2.inner#g04" to "#942B6B",
                "lancet2.inner#g05" to "#942B6B",
                "lancet2.inner#g06" to "#942B6B",
                "lancet2.inner#g07" to "#942B6B",
                "lancet2.inner#g08" to "#942B6B",
                "lancet2.inner#g09" to "#942B6B",
                "lancet2.inner#g10" to "#942B6B",
                "lancet2.inner#g11" to "#942B6B",
                "lancet2.middle" to "#842261",
                "lancet2.middle#g00" to "#842261",
                "lancet2.middle#g01" to "#842261",
                "lancet2.middle#g02" to "#842261",
                "lancet2.middle#g03" to "#842261",
                "lancet2.middle#g04" to "#842261",
                "lancet2.middle#g05" to "#842261",
                "lancet2.middle#g06" to "#842261",
                "lancet2.middle#g07" to "#842261",
                "lancet2.middle#g08" to "#842261",
                "lancet2.middle#g09" to "#842261",
                "lancet2.middle#g10" to "#842261",
                "lancet2.middle#g11" to "#842261",
                "lancet2.head" to "#751956",
                "lancet2.head#g00" to "#751956",
                "lancet2.head#g01" to "#751956",
                "lancet2.head#g02" to "#751956",
                "lancet2.head#g03" to "#751956",
                "lancet2.head#g04" to "#751956",
                "lancet2.head#g05" to "#751956",
                "lancet2.head#g06" to "#751956",
                "lancet2.head#g07" to "#751956",
                "lancet2.head#g08" to "#751956",
                "lancet2.head#g09" to "#751956",
                "lancet2.head#g10" to "#751956",
                "lancet2.head#g11" to "#751956",
                "spandrel2" to "#4E1741",
                "spandrel2#odd" to "#4E1741",
                "oc_lancet#l0" to "#F5D4DE",
                "oc_lancet#l1" to "#EEBAC9",
                "oc_lancet#l2" to "#E6A0B3",
                "oc_lancet#l3" to "#DD859D",
                "oc_lancet#l4" to "#D87892",
                "oc_lancet#l5" to "#CE5D7B",
                "oc_lancet#l6" to "#C33E64",
                "arch_spandrel#l0" to "#E6A0B3",
                "arch_spandrel#l1" to "#E293A8",
                "arch_spandrel#l2" to "#DD859D",
                "arch_spandrel#l3" to "#D36B86",
                "arch_spandrel#l4" to "#CE5D7B",
                "arch_spandrel#l5" to "#C94E70",
                "arch_spandrel#l6" to "#C33E64",
                "spandrel1.outer" to "#C33E64",
                "spandrel1.outer#g00" to "#C33E64",
                "spandrel1.outer#g01" to "#BF3A63",
                "spandrel1.outer#g02" to "#BB3662",
                "spandrel1.outer#g03" to "#B63260",
                "spandrel1.outer#g04" to "#B22E5F",
                "spandrel1.outer#g05" to "#AE2A5E",
                "spandrel1.outer#g06" to "#AA265D",
                "spandrel1.outer#g07" to "#A6215B",
                "spandrel1.outer#g08" to "#A11C5A",
                "spandrel1.outer#g09" to "#9D1759",
                "spandrel1.outer#g10" to "#991157",
                "spandrel1.outer#g11" to "#950956",
                "spandrel1.outer#g12" to "#950956",
                "spandrel1.outer#g13" to "#950956",
                "spandrel1.outer#g14" to "#950956",
                "spandrel1.outer#g15" to "#950956",
                "spandrel1.outer#g16" to "#950956",
                "spandrel1.outer#g17" to "#950956",
                "spandrel1.outer#g18" to "#950956",
                "spandrel1.outer#g19" to "#950956",
                "spandrel1.outer#g20" to "#950956",
                "spandrel1.outer#g21" to "#950956",
                "spandrel1.outer#g22" to "#950956",
                "spandrel1.outer#g23" to "#950956")),
        )
    }

    /** Étape 49 (7 déc. 2026) : 48DG et 48DP avec une lumière directionnelle
     *  sur la couronne (grandes lancettes et bordure ; crownLight 12, comme à
     *  l'étape 28, et 20, comme le cœur et T3). Aucune teinte ne change.
     *  Références : 48DG et 48DP (lumière de la couronne 0). */
    val ROSE_ABX_PISTES_49: List<Triple<String, String, RosacePalette>> by lazy {
        val e48 = ROSE_ABX_PISTES_48.associateBy { it.first }
        fun l(code: String, amt: Double) = e48.getValue("ROSE_A-48$code").let { (_, d, p) ->
            Triple("ROSE_A-49$code-lumiere${amt.toInt()}", d, p.copy(name = "Rose Laetare — A-49$code, 48$code avec lumière ${amt.toInt()} sur la couronne (étape 49)", crownLight = amt)) }
        listOf(e48.getValue("ROSE_A-48DG"), l("DG", 12.0), l("DG", 20.0), e48.getValue("ROSE_A-48DP"), l("DP", 12.0), l("DP", 20.0))
    }

    /** Étape 50 (7 déc. 2026). A retenue : 49DG-lumiere12 ; B1 retenue :
     *  B1-F (étape 9). B2 : B2-F1 (anneau grenat #740D3F) dont chaque pièce
     *  de l'anneau autour du médaillon prend un rose différent, en dégradé
     *  vertical comme les petites lancettes de la A (demande de Laetitia).
     *  B2-R1 : exactement les 12 teintes des petites lancettes, rose cristal
     *  #F5D4DE en haut → framboise #C33E64 en bas. B2-R2 : la même échelle
     *  décalée vers le soutenu (#E293A8 en haut → #A4205B en bas), pour que
     *  l'anneau garde son rôle de cadre autour du médaillon très pâle.
     *  A et B1 retenues exportées à côté pour comparaison. */
    val ROSE_ABX_PISTES_50: List<Triple<String, String, RosacePalette>> by lazy {
        val d12 = listOf("#F5D4DE", "#F2C7D4", "#EEBAC9", "#EAADBE", "#E6A0B3", "#E293A8", "#DD859D", "#D87892", "#D36B86", "#CE5D7B", "#C94E70", "#C33E64")
        val r2 = d12.drop(5) + listOf("#BB3762", "#B33060", "#AC285D", "#A4205B")
        val e9 = ROSE_ABX_PISTES_9.associateBy { it.first }
        val b2 = e9.getValue("ROSE_B2-F1-temoin")
        listOf(ROSE_ABX_PISTES_49.first { it.first == "ROSE_A-49DG-lumiere12" }, e9.getValue("ROSE_B1-F-fond-rose-cristal"), b2,
            Triple("ROSE_B2-R1-anneau-degrade-cristal-framboise", "B2", b2.third.copy(name = "Rose Laetare — B2-R1 anneau en dégradé #F5D4DE → #C33E64 (étape 50)",
                ringGradient = d12.map { c(it) })),
            Triple("ROSE_B2-R2-anneau-degrade-soutenu", "B2", b2.third.copy(name = "Rose Laetare — B2-R2 anneau en dégradé #E293A8 → #A4205B (étape 50)",
                ringGradient = r2.map { c(it) })))
    }

    /** PALETTE ROSE LAETARE / GAUDETE — VALIDÉE le 7 déc. 2026 (A, B1, B2 ;
     *  C2 validée auparavant : ROSE_C2).
     *  A : 49DG-lumiere12 (étape 49) — cœur et petites lancettes en dégradé
     *  vertical #F5D4DE → #C33E64, pétales et lobes en dégradé, grands
     *  écoinçons framboise #C33E64 → #950956, grandes lancettes grenat GR1
     *  (#8C0550 / #7F0448 / #71033F), bordure #4F0329, lumière 20 au cœur et
     *  12 sur la couronne.
     *  B1 : B1-F fond rose cristal (étape 9).
     *  B2 : B2-R2 (étape 50) — B2-F1 avec l'anneau du médaillon en dégradé
     *  vertical #DE879F (haut) → #AB275D (bas). */
    val ROSE_FINALE: List<Triple<String, String, RosacePalette>> by lazy {
        val a = ROSE_ABX_PISTES_49.first { it.first == "ROSE_A-49DG-lumiere12" }.third
        val b1 = ROSE_ABX_PISTES_9.first { it.first == "ROSE_B1-F-fond-rose-cristal" }.third
        val b2 = ROSE_ABX_PISTES_50.first { it.first == "ROSE_B2-R2-anneau-degrade-soutenu" }.third
        listOf(Triple("ROSE_A", "A", a.copy(name = "Rose Laetare — A (validée le 7 déc. 2026)")),
            Triple("ROSE_B1", "B1", b1.copy(name = "Rose Laetare — B1 (validée le 7 déc. 2026)")),
            Triple("ROSE_B2", "B2", b2.copy(name = "Rose Laetare — B2 (validée le 7 déc. 2026)")))
    }

    /** Ornement en verre clair (76 mm, impression UV opaque ; VALIDÉ le 3 nov.
     *  2026) : seuls la pierre et les plombs comptent, les pièces restent vides
     *  (VitrailConfig.rosaceClearGlass). Pierre ET plombs du même ivoire, à la
     *  manière d'un verre sablé : un seul trait, pour un rendu plus moderne.
     *  Écartés : plombs gris-brun #6E675B (écart trop marqué avec la pierre),
     *  pierre claire #D0C7B5 (moins nette sur le sapin), anthracite (s'efface
     *  devant un fond sombre). */
    val VERRE_SABLE = NOEL_A.copy(
        name = "Verre sablé (ornement en verre clair)",
        stone = c("#F4EFE6"),
        lead = c("#F4EFE6"),
        leadFine = c("#F4EFE6")
    )

    /** Ornement en verre clair, trait rouge de Noël (4 nov. 2026) : se voit
     *  sur un sapin comme devant un mur clair, et en vignette. Écartés : #FF2400
     *  (trop criard), #C8102E et #B01E2D (trop sombres sur le vert du sapin). */
    val VERRE_ROUGE = VERRE_SABLE.copy(
        name = "Verre clair, trait rouge",
        stone = c("#D7261E"),
        lead = c("#D7261E"),
        leadFine = c("#D7261E")
    )

    /** Ornement en verre clair, trait « ton doré » (4 nov. 2026), pour un sapin
     *  décoré d'or. Ocre doré MAT : l'encre UV standard n'a pas de reflet
     *  métallique (fiches produits : « ton doré », pas « or »). */
    val VERRE_OR = VERRE_SABLE.copy(
        name = "Verre clair, trait ton doré",
        stone = c("#C9A23A"),
        lead = c("#C9A23A"),
        leadFine = c("#C9A23A")
    )

    /** Ornement en verre clair, trait « ton argenté » (4 nov. 2026), pour un
     *  sapin décoré d'argent. Gris froid MAT (pas de reflet métallique) ; très
     *  lisible sur un sapin ou du bleu nuit, il s'efface devant un mur clair. */
    val VERRE_ARGENT = VERRE_SABLE.copy(
        name = "Verre clair, trait ton argenté",
        stone = c("#C3C8CE"),
        lead = c("#C3C8CE"),
        leadFine = c("#C3C8CE")
    )

    val ALL = listOf(GRENAT_OR, CATHEDRALE, CATHEDRALE_C, EMERALD_DEPTHS, OCEAN_REVERIE, SUNSET_REVERIE, ORCHID_SHADOW, VERT_IVOIRE_OR, NOEL_A, NOEL_B1, NOEL_B2, NOEL_C, ROUGE_A, ROUGE_B1, ROUGE_B2, ROUGE_C, ROUGE_C2, VIOLET_A, VIOLET_B1, VIOLET_B2, VIOLET_C,
        NOIR_BLEUTE_A, NOIR_BLEUTE_B1, NOIR_BLEUTE_B2, NOIR_BLEUTE_C, VERT_A, VERT_B1, VERT_B2, VERT_C, VERT_C2,
        MARIAL_MAJESTE_A, MARIAL_MAJESTE_B1, MARIAL_MAJESTE_B2, MARIAL_C, MARIAL_C2, VIOLET_C2, NOEL_C2, ROSE_C2)

    /** Pierre sombre : un anthracite, comme les pierres volcaniques (pierre de
     *  Volvic) ou un remplage vu à contre-jour. S'emploie avec
     *  palette.copy(stone = RosacePalettes.PIERRE_ANTHRACITE). Pour une
     *  lecture « plombs seuls », prendre plutôt palette.copy(stone = palette.lead). */
    val PIERRE_ANTHRACITE: ColorRGBa = c("#4A4743")
}

/**
 * Couleurs de la rosace : chaque pièce prend la couleur de son type et de
 * sa position (voir RosaceGeometry.colorOf). Remplace les couleurs tirées
 * par le PaletteSystem ; ne consomme AUCUN tirage aléatoire.
 * - rosace rayonnante (RosaceCompositionSystem) : scheme (RosaceScheme) ;
 * - rosace médiévale sobre (MedievalRosaceCompositionSystem) et dessins B
 *   et C (RosaceStyles.kt) : palette (RosacePalette).
 */
fun applyRosaceColors(guide: RosaceGuide, cellColors: MutableList<ColorRGBa>, scheme: RosaceScheme, palette: RosacePalette) {
    val geometry = guide.geometry
    // rayon médian des pièces de pétale : sépare pièces intérieures et extérieures (damier, étape 25)
    val petalMidRadius = if (palette.petalChecker == 0.0) 0.0 else guide.unitPieces.filter { it.role == "mid1@petal" }
        .map { it.polygon.centroid.let { c -> hypot(c.x, c.y) } }.sorted().let { if (it.isEmpty()) 0.0 else (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
    for (i in cellColors.indices) {
        val p = guide.unitPieces[i]
        cellColors[i] = when {
            geometry == null -> rosacePieceColor(
                if (palette.flowerLight != null && (p.role == "mid1@petal" || p.role == "mid0@flame"))
                    palette.copy(lightAmount = palette.flowerLight)
                else if (palette.unlitBorder && p.role.substringBefore('@') == "deepBig") palette.copy(lightAmount = 0.0)
                else palette, p.polygon) { pal ->
                pal.petalSplit?.let { petalSplitColor(it, p.role, p.polygon) }
                    ?: (if (pal.symQualifiers) symmetricOverride(pal, p.role, p.polygon) else null)
                    ?: (if (pal.ringGradient.isNotEmpty() && p.role == "cen1") ringGradientColor(pal.ringGradient, p.polygon) else null)
                    ?: pal.colorOfRole(p.role) }
                .let { col ->
                    if (palette.goldFlameLight != 0.0 && p.role == "mid0@flame" && col == palette.gold)
                        rosaceDirectionalLight(col, p.polygon, palette.goldFlameLight, palette.lightSkew, palette.lightShadow) else col
                }
                .let { col ->
                    if (palette.starLight != 0.0 && p.role.substringAfter('@', "").startsWith("branch"))
                        rosaceDirectionalLight(col, p.polygon, palette.starLight, palette.lightSkew, palette.lightShadow) else col
                }
                .let { col ->
                    palette.roleLight[p.role.substringBefore('@')]?.let { rosaceDirectionalLight(col, p.polygon, it, palette.lightSkew, palette.lightShadow) } ?: col
                }
                .let { col ->
                    val e = palette.crossEnds
                    if (e != null && p.role == "cross" && p.polygon.centroid.let { hypot(it.x, it.y) } > 0.85)
                        rosaceDirectionalLight(e, p.polygon, palette.roleLight["deepBig"] ?: 0.0, palette.lightSkew, palette.lightShadow) else col
                }
                .let { col ->
                    val verre = col != palette.gold && p.role.substringAfter('@', "").substringBefore('#') != "host"
                    // la croix est un seul verre si varyCross = false (étape 16)
                    val varie = verre && (palette.varyCross || p.role.substringBefore('@') != "cross") &&
                            (palette.varyBorder || p.role.substringBefore('@') != "deepBig") &&
                            (palette.fixedTags.isEmpty() || (p.role.substringBefore('@') !in palette.fixedTags &&
                                    p.role.substringAfter('@', "").substringBefore('#') !in palette.fixedTags))
                    var x = col
                    val ecart = palette.pieceVariationByTag[p.role.substringAfter('@', "").substringBefore('#')] ?: palette.pieceVariation
                    if (varie && ecart != 0.0) {
                        // jamais sous le plomb + 0,03 (règle du plomb), sauf si la
                        // pièce y était déjà
                        val l0 = OkLab.toLab(x)[0]
                        val plancher = min(l0, OkLab.toLab(palette.lead)[0] + 0.03)
                        val pv = palette.petalVariation
                        x = if (pv != null && p.role == "mid1@petal") {
                            // un seul verre par pétale : même écart pour toutes ses
                            // pièces (pétale = quart du disque), écart minime entre pièces
                            val q = petalQuarter(p.polygon)
                            pieceVariationColor(pieceVariationColor(x, q, pv), p.polygon, 0.15 * pv)
                        } else pieceVariationColor(x, p.polygon, ecart)
                        val l1 = OkLab.toLab(x)
                        if (l1[0] < plancher) x = OkLab.fromLab(plancher, l1[1], l1[2])
                    }
                    if (varie && palette.pieceChromaVariation != 0.0) x =
                        if (palette.petalVariation != null && p.role == "mid1@petal")
                        // petalVariation 0 : quatre pétales identiques (ni clarté
                        // ni saturation ne varient), étape 15
                            if (palette.petalVariation > 0.0)
                                pieceChromaColor(x, petalQuarter(p.polygon), 0.5 * palette.pieceChromaVariation) else x
                        else pieceChromaColor(x, p.polygon, palette.pieceChromaVariation)
                    // éclaircissement des verres de couleur, hors croix et bordure (étape 19)
                    val base = p.role.substringBefore('@')
                    val lift = if (base == "out0" || base == "out1") palette.fieldLift ?: palette.glassLift else palette.glassLift
                    if (verre && lift != 0.0 && base !in setOf("cross", "deepBig"))
                        x = OkLab.lighten(x, lift / 100.0)
                    // écart entre pièces d'un pétale, identique pour les quatre pétales (étape 24)
                    if (verre && palette.petalPieceVariation != 0.0 && p.role == "mid1@petal")
                        x = pieceVariationColor(x, foldedPetalPoint(p.polygon), palette.petalPieceVariation)
                    if (verre && palette.petalChecker != 0.0 && p.role == "mid1@petal") {
                        val c = p.polygon.centroid
                        val cote = if (abs(c.y) > abs(c.x)) 1.0 else -1.0          // côté de l'axe (diagonale) du pétale
                        val anneau = if (hypot(c.x, c.y) < petalMidRadius) 1.0 else -1.0  // intérieur / extérieur
                        val alterne = if (palette.petalCheckerAlternate && c.x * c.y < 0) -1.0 else 1.0
                        x = OkLab.lighten(x, cote * anneau * alterne * palette.petalChecker / 100.0)
                    }
                    if (verre) palette.hueRamp?.let { x = hueRampColor(x, it) }
                    if (!verre && palette.goldLight != 0.0 && col == palette.gold)
                        x = goldLitColor(x, p.polygon, palette.goldLight, palette.goldShadowHue, palette.lightSkew, palette.lightShadow)
                    x
                }
            // or modelé (violet A, 30 nov. 2026) : seulement si goldLight ≠ 0 ;
            // les pièces d'or sont reconnues à leur teinte (or soutenu, or chaud…)
            geometry.sober && palette.goldLight != 0.0 && estOr(geometry.medievalColorOf(p, palette)) ->
                goldLitColor(geometry.medievalColorOf(p, palette), p.polygon, palette.goldLight, palette.goldShadowHue,
                    palette.lightSkew, palette.lightShadow)
            // unlitBorder : la bordure (spandrel2) sans lumière directionnelle (violet A, 30 nov. 2026)
            geometry.sober -> rosacePieceColor(if (palette.unlitBorder && p.kind == "spandrel2") palette.copy(lightAmount = 0.0) else palette,
                p.polygon) { pal -> geometry.medievalColorOf(p, pal) }
            else -> geometry.colorOf(p.kind, p.role, p.angle, scheme)
        }
    }
}

/** Biseau métallique des branches d'étoile (B2, 26 nov. 2026) : chaque
 *  branche est traitée comme une lame à deux facettes de part et d'autre de
 *  son axe. La facette tournée vers la lumière (GlassStyle.lightDirection)
 *  est plus claire de « facet », l'autre plus sombre d'autant (selon
 *  l'orientation de la branche par rapport à la lumière) ; une arête
 *  brillante (« ridge », largeur « ridgeWidth » en fraction de la
 *  demi-largeur) longe l'axe, légèrement décalée vers la facette éclairée.
 *  Purement multiplicatif, comme tout le shader (aucun blanc ajouté).
 *  flipY : sens vertical de c_boundsPosition (comme C2_SHADE_FLIP_Y) ; si
 *  la facette claire se trouve du côté opposé à la lumière, passer à true. */
data class StarBevel(
    val facet: Double = 0.12,
    val ridge: Double = 0.10,
    val ridgeWidth: Double = 0.14,
    val flipY: Boolean = false
)

/** Pétales en deux matières, d'après la C2 noire V1-BC (25 nov. 2026) :
 *  - corps : la base du pétale (jusqu'à l'arc 0,60) et la flamme, dans un
 *    même verre (body), qui s'éclaircit en douceur du calice vers les pointes
 *    (bodyLift en clarté OKLab, « smoothstep » entre les rayons 0,18 et 0,50,
 *    comme veinGradient de la noire) ;
 *  - pointes givrées : le reste du pétale (tip) ;
 *  - faces en miroir, comme dans la noire : la face qui regarde le bras
 *    vertical est plus claire de bodyFaces (corps) ou tipFaces (pointes).
 *  Les triangles et l'anneau du calice gardent leur or ; la lumière
 *  directionnelle de la palette s'applique ensuite, comme aux autres pièces. */
data class PetalSplit(
    val body: ColorRGBa,
    val bodyLift: Double,
    val tip: ColorRGBa,
    val bodyFaces: Double = 0.04,
    val tipFaces: Double = 0.06
)

/** Couleur d'une pièce de pétale (mid1@petal) ou de flamme (mid0@flame)
 *  selon un PetalSplit ; null pour toute autre pièce. */
internal fun petalSplitColor(s: PetalSplit, role: String, polygon: Polygon): ColorRGBa? {
    if (role != "mid1@petal" && role != "mid0@flame") return null
    val p = C2Piece(role, polygon)
    val face = if (p.lightFace) 0.5 else -0.5
    if (role == "mid1@petal" && !p.inner) return OkLab.lighten(s.tip, face * s.tipFaces)
    val t = ((p.r - 0.18) / (0.50 - 0.18)).coerceIn(0.0, 1.0)
    return OkLab.lighten(s.body, s.bodyLift * t * t * (3 - 2 * t) + face * s.bodyFaces)
}

/** Couleur de la pierre : celle du RosaceScheme (rosace rayonnante) ou de la
 *  RosacePalette (tous les autres dessins). */
fun rosaceStoneColor(guide: RosaceGuide, scheme: RosaceScheme, palette: RosacePalette): ColorRGBa {
    val geometry = guide.geometry
    return if (geometry == null || geometry.sober) palette.stone else scheme.stone
}

/** Plombs épais de la hiérarchie (dessins B et C), par-dessus les plombs fins.
 *  leadWidth : LeadStyle.width, déjà mis à l'échelle de l'export. */
fun drawRosaceLeadLines(drawer: Drawer, guide: RosaceGuide, offset: Vector2, leadColor: ColorRGBa, leadWidth: Double,
                        minFactor: Double = 0.0, trimEnds: Boolean = false) {
    if (guide.leadLines.isEmpty()) return
    val thinEnds = if (trimEnds) rosaceThinLeadEnds(guide, offset, leadWidth) else emptyList()
    fun isThinEnd(p: Vector2) = thinEnds.any { (it - p).length < 0.01 }
    drawer.isolated {
        drawer.shadeStyle = null
        drawer.fill = null
        drawer.stroke = leadColor
        drawer.lineCap = LineCap.ROUND
        for (ln in guide.leadLines) {
            if (ln.points.size < 2) continue
            val pts = ln.points.map { Vector2(it.x + offset.x, it.y + offset.y) }
            val n = if (ln.closed) pts.size else pts.size - 1
            val segments = (0 until n).map { k ->
                val a = pts[k]
                val b = pts[(k + 1) % pts.size]
                Segment2D(a, Vector2(a.x + (b.x - a.x) / 3.0, a.y + (b.y - a.y) / 3.0), Vector2(a.x + 2.0 * (b.x - a.x) / 3.0, a.y + 2.0 * (b.y - a.y) / 3.0), b)
            }
            val w = leadWidth * maxOf(ln.factor, minFactor)
            drawer.strokeWeight = w
            val ends = if (ln.closed || !trimEnds) emptyList() else listOf(pts.first(), pts.last())
            if (ends.none { isThinEnd(it) }) {
                drawer.contour(ShapeContour.fromSegments(segments, closed = ln.closed))
            } else {
                // Extrémité droite là où le plomb s'arrête sur un plomb plus
                // fin (l'arrondi débordait de l'autre côté), ronde ailleurs :
                // un disque de même diamètre équivaut à l'extrémité ronde.
                drawer.lineCap = LineCap.BUTT
                drawer.contour(ShapeContour.fromSegments(segments, closed = false))
                drawer.lineCap = LineCap.ROUND
                for (e in ends) if (!isThinEnd(e)) {
                    drawer.stroke = null; drawer.fill = leadColor
                    drawer.circle(e, 0.5 * w)
                    drawer.fill = null; drawer.stroke = leadColor
                }
            }
        }
    }
}

/**
 * Extrémités des plombs épais qui s'arrêtent sur un plomb plus fin (par
 * exemple les bords de la croix de C2 sur le cercle de l'hostie) : en
 * pixels du cadre, décalage compris. Un plomb « arrive » sur un autre si son
 * extrémité est à moins d'un quart de largeur de plomb de son tracé.
 */
fun rosaceThinLeadEnds(guide: RosaceGuide, offset: Vector2, leadWidth: Double): List<Vector2> {
    val lines = guide.leadLines.filter { it.points.size > 1 }.map { ln ->
        ln.points.map { Vector2(it.x + offset.x, it.y + offset.y) }.let { if (ln.closed) it + it[0] else it } to ln
    }
    fun dist(p: Vector2, pts: List<Vector2>): Double {
        var best = Double.MAX_VALUE
        for (k in 0 until pts.size - 1) {
            val a = pts[k]; val ab = pts[k + 1] - a
            val t = if (ab.squaredLength < 1e-12) 0.0 else ((p - a).dot(ab) / ab.squaredLength).coerceIn(0.0, 1.0)
            best = min(best, (a + ab * t - p).length)
        }
        return best
    }
    val tol = 0.25 * leadWidth
    val out = mutableListOf<Vector2>()
    for ((pts, ln) in lines) {
        if (ln.closed || ln.factor <= 0.0) continue
        for (e in listOf(pts.first(), pts.last())) {
            val others = lines.filter { it.second !== ln && it.second.factor > 0.0 && dist(e, it.first) < tol }
            if (others.isNotEmpty() && others.maxOf { it.second.factor } < ln.factor) out.add(e)
        }
    }
    return out
}

/** Contour à segments droits d'une pièce (la rosace n'a pas d'arêtes courbées). */
fun straightContour(cell: List<Vector2>): ShapeContour {
    val segments = cell.indices.map { k ->
        val a = cell[k]
        val b = cell[(k + 1) % cell.size]
        Segment2D(
            a,
            Vector2(a.x + (b.x - a.x) / 3.0, a.y + (b.y - a.y) / 3.0),
            Vector2(a.x + 2.0 * (b.x - a.x) / 3.0, a.y + 2.0 * (b.y - a.y) / 3.0),
            b
        )
    }
    return ShapeContour.fromSegments(segments, closed = true)
}

/** Cercle en quatre arcs de Bézier. */
private fun circleContour(c: Vector2, r: Double): ShapeContour {
    val k = 0.5522847498 * r
    val pts = listOf(Vector2(c.x + r, c.y), Vector2(c.x, c.y + r), Vector2(c.x - r, c.y), Vector2(c.x, c.y - r))
    val tangents = listOf(Vector2(0.0, k), Vector2(-k, 0.0), Vector2(0.0, -k), Vector2(k, 0.0))
    val segments = (0 until 4).map { i ->
        val a = pts[i]; val b = pts[(i + 1) % 4]
        val ta = tangents[i]; val tb = tangents[(i + 1) % 4]
        Segment2D(a, Vector2(a.x + ta.x, a.y + ta.y), Vector2(b.x - tb.x, b.y - tb.y), b)
    }
    return ShapeContour.fromSegments(segments, closed = true)
}

/** Pierre : disque plein sous le verre (les vitraux le recouvrent ensuite). */
fun drawRosaceStone(drawer: Drawer, guide: RosaceGuide, offset: Vector2, stone: ColorRGBa) {
    if (!guide.hasStone) return
    drawer.isolated {
        drawer.shadeStyle = null
        drawer.stroke = null
        drawer.fill = stone
        drawer.contour(circleContour(Vector2(guide.center.x + offset.x, guide.center.y + offset.y), guide.radius))
    }
}

/** Contour extérieur de la pierre, par-dessus tout. */
fun drawRosaceRim(drawer: Drawer, guide: RosaceGuide, offset: Vector2, leadColor: ColorRGBa, leadWidth: Double) {
    drawer.isolated {
        drawer.shadeStyle = null
        drawer.fill = null
        drawer.stroke = leadColor
        drawer.strokeWeight = leadWidth * 2.3
        drawer.contour(circleContour(Vector2(guide.center.x + offset.x, guide.center.y + offset.y), guide.radius))
    }
}

// ================================================================ géométrie (JTS)

private val GF = GeometryFactory()

private fun polar(r: Double, a: Double) = Coordinate(r * cos(a), r * sin(a))
private fun clamp(x: Double, a: Double, b: Double) = max(a, min(b, x))
private fun dist(a: Coordinate, b: Coordinate) = hypot(a.x - b.x, a.y - b.y)
private fun line(cs: List<Coordinate>): LineString = GF.createLineString(cs.toTypedArray())
private fun pointAt(c: Coordinate) = GF.createPoint(c)

/** Arrondi « à la Python » (demi vers le pair), pour reproduire le prototype. */
private fun pyRound(x: Double): Long = Math.rint(x).toLong()

private fun union(gs: List<Geometry>): Geometry = OverlayNGRobust.union(gs)
private fun inter(a: Geometry, b: Geometry): Geometry = OverlayNGRobust.overlay(a, b, OverlayNG.INTERSECTION)
private fun diff(a: Geometry, b: Geometry): Geometry = OverlayNGRobust.overlay(a, b, OverlayNG.DIFFERENCE)

private fun bufferMitre(g: Geometry, d: Double): Geometry =
    BufferOp.bufferOp(g, d, BufferParameters(16, BufferParameters.CAP_ROUND, BufferParameters.JOIN_MITRE, 5.0))

private fun rotate(g: Geometry, a: Double): Geometry = AffineTransformation.rotationInstance(a).transform(g)
private fun mirrorX(g: Geometry): Geometry = AffineTransformation.scaleInstance(1.0, -1.0).transform(g)

private fun polygonsOf(g: Geometry): List<Polygon> = when (g) {
    is Polygon -> if (g.isEmpty) emptyList() else listOf(g)
    is GeometryCollection -> (0 until g.numGeometries).flatMap { polygonsOf(g.getGeometryN(it)) }
    else -> emptyList()
}

private fun lineStringsOf(g: Geometry): List<LineString> = when (g) {
    is LineString -> if (g.isEmpty) emptyList() else listOf(g)
    is GeometryCollection -> (0 until g.numGeometries).flatMap { lineStringsOf(g.getGeometryN(it)) }
    else -> emptyList()
}

/** Cercle (polyligne fermée) ; nombre de sommets multiple de 48. */
private fun circ(c: Coordinate, r: Double, n: Int? = null): LineString {
    val n0 = n ?: max(48, (r * 900).toInt())
    val nn = 48 * max(1L, pyRound(n0 / 48.0)).toInt()
    return line((0..nn).map { k -> Coordinate(c.x + r * cos(2 * PI * k / nn), c.y + r * sin(2 * PI * k / nn)) })
}

private fun archHeight(ratio: Double) = sqrt(ratio * ratio - (ratio - 0.5) * (ratio - 0.5))

/**
 * Arc brisé (deux arcs de cercle de rayon ratio × ouverture) entre les
 * naissances pl et pr ; la pointe est du côté extérieur de la rosace.
 */
private fun arch(pl: Coordinate, pr: Coordinate, ratio: Double, n: Int = 28): Pair<List<Coordinate>, Coordinate> {
    val span = dist(pl, pr)
    val rad = span * ratio
    val ux = (pr.x - pl.x) / span
    val uy = (pr.y - pl.y) / span
    var nx = -uy
    var ny = ux
    val mx = (pl.x + pr.x) / 2
    val my = (pl.y + pr.y) / 2
    if (nx * mx + ny * my < 0) { nx = -nx; ny = -ny }
    val cl = Coordinate(pl.x + ux * rad, pl.y + uy * rad)
    val cr = Coordinate(pr.x - ux * rad, pr.y - uy * rad)
    val h = sqrt(max(rad * rad - (rad - span / 2) * (rad - span / 2), 0.0))
    val apex = Coordinate(mx + nx * h, my + ny * h)
    fun arc(c: Coordinate, a: Coordinate, b: Coordinate): List<Coordinate> {
        val t0 = atan2(a.y - c.y, a.x - c.x)
        val t1 = atan2(b.y - c.y, b.x - c.x)
        val d = (t1 - t0 + PI).mod(2 * PI) - PI
        return (0..n).map { k -> Coordinate(c.x + rad * cos(t0 + d * k / n), c.y + rad * sin(t0 + d * k / n)) }
    }
    return Pair(arc(cl, pl, apex) + arc(cr, apex, pr).drop(1), apex)
}

/** Contour d'un polylobe (trilobe, quadrilobe…) inscrit dans un cercle de rayon R. */
private fun foilOutline(c: Coordinate, r: Double, lobes: Int, a0: Double, cusp: Double = 0.62): LineString {
    val rho = r * (1 - cusp) * 1.15
    val d = r - rho
    val parts = mutableListOf<Geometry>(pointAt(c).buffer(r * cusp * 0.95, 48))
    for (k in 0 until lobes) {
        val a = a0 + 2 * PI * k / lobes
        parts.add(pointAt(Coordinate(c.x + d * cos(a), c.y + d * sin(a))).buffer(rho, 48))
    }
    val shape = polygonsOf(union(parts)).maxByOrNull { it.area }!!
    return line(shape.exteriorRing.coordinates.toList())
}

private fun wedge(a0: Double, a1: Double, r: Double = 2.0): Polygon {
    val cs = listOf(Coordinate(0.0, 0.0)) + (0..8).map { k -> polar(r, a0 + (a1 - a0) * k / 8) } + listOf(Coordinate(0.0, 0.0))
    return GF.createPolygon(cs.toTypedArray())
}

/** Découpe un polygone par des lignes (les pièces voisines partagent exactement leurs arêtes). */
private fun splitBy(poly: Polygon, lines: List<LineString>): List<Polygon> {
    val pb = poly.buffer(1e-9)
    val ls = mutableListOf<Geometry>()
    for (ln in lines) {
        val x = inter(ln, pb)
        if (!x.isEmpty) ls.addAll(lineStringsOf(x))
    }
    if (ls.isEmpty()) return listOf(poly)
    val rings = mutableListOf<Geometry>(line(poly.exteriorRing.coordinates.toList()))
    for (i in 0 until poly.numInteriorRing) rings.add(line(poly.getInteriorRingN(i).coordinates.toList()))
    val noded = union(rings + ls)
    val pz = Polygonizer()
    pz.add(noded)
    val big = poly.buffer(1e-7)
    val parts = pz.polygons.map { it as Polygon }.filter { it.area > 1e-6 && big.contains(it.interiorPoint) }
    return parts.ifEmpty { listOf(poly) }
}

/** Retire les trous éventuels d'une pièce en la recoupant (les cellules du pipeline n'ont pas de trous). */
private fun withoutHoles(p: Polygon, depth: Int = 0): List<Polygon> {
    if (p.numInteriorRing == 0 || depth > 6) return listOf(p)
    val hc = p.getInteriorRingN(0).centroid.coordinate
    val env = p.envelopeInternal
    val cut = line(listOf(Coordinate(env.minX - 1, hc.y), Coordinate(env.maxX + 1, hc.y)))
    return splitBy(p, listOf(cut)).flatMap { withoutHoles(it, depth + 1) }
}

private fun symmetrize(op: Geometry, axis: Double): Polygon {
    val l = rotate(op, -axis)
    val halfPlane = GF.createPolygon(arrayOf(Coordinate(-2.0, 0.0), Coordinate(2.0, 0.0), Coordinate(2.0, 2.0), Coordinate(-2.0, 2.0), Coordinate(-2.0, 0.0)))
    val half = inter(l, halfPlane)
    var full = union(listOf(half, mirrorX(half)))
    full = bufferMitre(bufferMitre(full, 1e-9), -1e-9)
    val p = polygonsOf(full).maxByOrNull { it.area }!!
    return rotate(p, axis) as Polygon
}

/** Espacement du réseau de losanges, par type d'ouverture découpée en champ. */
private val LANCET_SPACING = mapOf(
    "sub_lancet" to 0.050, "lancet2" to 0.062, "arch_spandrel" to 0.048, "spandrel1" to 0.070, "oc_lancet" to 0.040
)

/**
 * Filet de bordure coupé à intervalles réguliers + réseau de losanges, dans
 * le repère de l'axe de l'ouverture (symétrique par construction).
 */
private fun lancetPieces(op: Polygon, ang: Double, s: Double, fillet: Double): List<Pair<Polygon, String>> {
    val l = rotate(op, -ang) as Polygon
    val env = l.envelopeInternal
    val minx = env.minX
    val maxx = env.maxX
    val inner: Geometry = if (fillet > 0) bufferMitre(l, -fillet) else l
    val out = mutableListOf<Pair<Polygon, String>>()
    if (fillet > 0) {
        val band = diff(l, inner)
        val cuts = mutableListOf<LineString>()
        var k = 1
        while (k < 60 && minx + fillet + k * s < maxx) {
            val x = minx + fillet + k * s
            cuts.add(line(listOf(Coordinate(x, -1.0), Coordinate(x, 1.0))))
            k++
        }
        cuts.add(line(listOf(Coordinate(maxx - 0.25 * (maxx - minx), 0.0), Coordinate(maxx + 1, 0.0))))
        for (g in polygonsOf(band)) {
            if (g.area < 1e-6) continue
            for (q in splitBy(g, cuts)) {
                val kk = floor((q.interiorPoint.x - minx - fillet) / s).toLong()
                out.add(q to "fillet${kk.mod(2)}")
            }
        }
    }
    val diag = mutableListOf<LineString>()
    for (k in -60 until 100) {
        val o = minx + k * s
        diag.add(line(listOf(Coordinate(o - 3, -3.0), Coordinate(o + 3, 3.0))))
        diag.add(line(listOf(Coordinate(o - 3, 3.0), Coordinate(o + 3, -3.0))))
    }
    for (g in polygonsOf(inner)) {
        for (q in splitBy(g, diag)) {
            val p = q.interiorPoint
            val u = p.x + p.y
            val v = p.x - p.y
            val t = (floor((u - minx) / s).toLong() + floor((v - minx) / s).toLong()).mod(2)
            out.add(q to "field$t")
        }
    }
    return out.map { (q, role) -> (rotate(q, ang) as Polygon) to role }
}

/**
 * Lancette coupée en grands PANNEAUX par des traverses perpendiculaires à
 * son axe, tous les s (rosace médiévale sobre) ; rôles field0 / field1
 * alternés d'un panneau à l'autre. Dans le repère de l'axe : symétrique
 * par construction.
 */
private fun barPieces(op: Polygon, ang: Double, s: Double): List<Pair<Polygon, String>> {
    val l = rotate(op, -ang) as Polygon
    val env = l.envelopeInternal
    val minx = env.minX
    val maxx = env.maxX
    val bars = mutableListOf<LineString>()
    var k = 1
    while (k < 80 && minx + k * s < maxx) {
        val x = minx + k * s
        bars.add(line(listOf(Coordinate(x, -3.0), Coordinate(x, 3.0))))
        k++
    }
    val out = mutableListOf<Pair<Polygon, String>>()
    for (q in splitBy(l, bars)) {
        val t = floor((q.interiorPoint.x - minx) / s).toLong().mod(2)
        out.add((rotate(q, ang) as Polygon) to "field$t")
    }
    return out
}

/**
 * Géométrie d'une rosace à `rotations` secteurs, en unités (rayon 1).
 * Calculée une seule fois par réglage (voir of()).
 *
 * sober = true : rosace MÉDIÉVALE SOBRE (MedievalRosaceCompositionSystem) :
 * - couronne : plus de quadrilobes au bord, meneaux prolongés jusqu'au
 *   cercle extérieur ;
 * - lancettes coupées en panneaux par des traverses (ni losanges ni
 *   filets) ; pétales, fonds et lancettes de l'oculus en une seule pièce ;
 * - oculus central agrandi (× 1,45, au plus 0,36), découpé en un cœur rond
 *   et une pièce par lobe.
 * sober = false : la rosace rayonnante d'origine, inchangée.
 */
class RosaceGeometry private constructor(
    val rotations: Int,
    val sober: Boolean,
    /** Rosace sobre : diamètre du médaillon central (1,0 = prototype). */
    val medallionScale: Double,
    /** Rosace sobre : hauteur des panneaux des lancettes de l'étoile. */
    val starPanelHeight: Double,
    /** Épaisseur de la pierre, en multiple de celle du prototype (1,0). */
    val stoneScale: Double
) {

    companion object {
        private data class Key(val rotations: Int, val sober: Boolean, val medallionScale: Double, val starPanelHeight: Double, val stoneScale: Double)
        private val cache = mutableMapOf<Key, RosaceGeometry>()

        /** Géométrie (mise en cache) pour ce nombre de rotations et ce style.
         *  medallionScale et starPanelHeight ne servent qu'à la rosace sobre.
         *  stoneScale amincit (< 1) ou épaissit la pierre ; 1,0 = toutes les
         *  rosaces existantes (géométrie inchangée). */
        fun of(rotations: Int, sober: Boolean = false, medallionScale: Double = 1.0, starPanelHeight: Double = 0.09, stoneScale: Double = 1.0): RosaceGeometry = synchronized(cache) {
            val key = if (sober) Key(rotations, true, medallionScale, starPanelHeight, stoneScale) else Key(rotations, false, 1.0, 0.09, stoneScale)
            cache.getOrPut(key) { RosaceGeometry(key.rotations, key.sober, key.medallionScale, key.starPanelHeight, key.stoneScale) }
        }

        /** Ouverture minimale d'une sous-lancette (rayon de la rosace = 1). */
        const val SPLIT_MIN_CHORD = 0.05
    }

    private class Node(
        val c: Double, val w: Double, val s: Double, val level: Int,
        val head: List<Coordinate>, val lw: Double
    ) {
        var split = false
        var s2 = 0.0
        var oculus: Pair<Coordinate, Double>? = null
        var childLw = 0.0
    }

    private class Head(val center: Coordinate, val rho: Double, val axis: Double, val level: Int)

    val N: Int
    private val STEP: Double
    private val H: Double
    /** Alternance de couleurs d'un secteur à l'autre (seulement si rotations est pair). */
    val alternate: Boolean
    private val W1: Double
    private val W2: Double
    private val W3: Double
    private val R_OUT = 0.965
    private val R_MID = 0.60
    private val R_OC: Double
    private val spr1: Double
    private val m2: Int
    private val h2: Double
    private val spr3: Double
    private val chord2: Double
    private val rosR: Double
    private val rosRadius: Double
    private val ocLobes: Int
    private val ocCrown: Boolean
    private val ocS: Double
    private val R_CORE: Double
    private val lancet2Axes: List<Double>
    private val nodes = mutableListOf<Node>()
    private val heads = mutableListOf<Head>()
    private val leaves = mutableListOf<Node>()
    private val root: Node

    init {
        require(rotations in 3..48) { "rotations doit être entre 3 et 48 (reçu : $rotations)" }
        N = rotations
        STEP = 2 * PI / N
        H = STEP / 2
        alternate = N % 2 == 0
        val ws = clamp(sqrt(sin(H) / sin(PI / 12)), 0.75, 1.25)
        W1 = 0.021 * ws * stoneScale; W2 = 0.013 * ws * stoneScale; W3 = 0.008 * ws * stoneScale
        // anneau 1 : une lancette par secteur
        val rOc = clamp(0.040 / sin(H), 0.15, 0.36)
        R_OC = if (sober) min(rOc * 1.45, 0.36) else rOc   // sobre : centre agrandi
        spr1 = R_MID / (cos(H) + 2 * sin(H) * archHeight(0.95))      // pointe de l'arc sur l'anneau médian
        // anneau 2 : lancettes d'environ 15°
        m2 = max(1L, pyRound(2 * H / (15.0 * PI / 180.0))).toInt()
        h2 = H / m2
        val a2 = R_OUT - 0.028
        spr3 = a2 / (cos(h2) + 2 * sin(h2) * archHeight(0.9))
        chord2 = 2 * spr3 * sin(h2)
        rosRadius = 0.22 * chord2
        rosR = R_OUT - 0.6 * W1 - rosRadius - 0.004
        // oculus central
        ocLobes = if (N % 2 == 0 && N >= 8) N / 2 else N
        ocCrown = R_OC >= 0.19
        if (ocCrown) {
            ocS = R_OC / (cos(H) + 2 * sin(H) * archHeight(1.0))
            R_CORE = min(0.45 * R_OC * (if (sober) medallionScale else 1.0), ocS - 0.03)
        } else {
            ocS = 0.0
            R_CORE = R_OC
        }
        lancet2Axes = (0 until m2).map { i -> -H + h2 * (2 * i + 1) }
        root = tracery(0.0, H, spr1, 0)
    }

    // ------------------------------------------------------------ remplage récursif

    private fun width(level: Int) = listOf(W1, W2, W3 * 1.3, W3)[min(level, 3)]

    private fun tracery(c: Double, w: Double, s: Double, level: Int): Node {
        val ratio = if (level == 0) 0.95 else 1.0
        val (head, apex) = arch(polar(s, c - w), polar(s, c + w), ratio)
        val node = Node(c, w, s, level, head, width(level))
        nodes.add(node)
        val chord = 2 * s * sin(w)
        val s2 = s - 0.25 * chord
        val childChord = 2 * s2 * sin(w / 2)
        if (childChord >= SPLIT_MIN_CHORD && s2 >= R_OC + 0.03 && level < 3) {
            node.split = true
            node.s2 = s2
            node.childLw = width(level + 1)
            val kids = listOf(tracery(c - w / 2, w / 2, s2, level + 1), tracery(c + w / 2, w / 2, s2, level + 1))
            // oculus de tête : plus grand cercle sur l'axe entre l'arc et les deux sous-arcs
            val lines = listOf(line(head) to node.lw) + kids.map { line(it.head) to it.lw }
            val ra = hypot(apex.x, apex.y)
            var bestAv = 0.0
            var bestT = s2
            for (k in 1 until 80) {
                val t = s2 + (ra - s2) * k / 80
                val p = pointAt(polar(t, c))
                val av = lines.minOf { (l, lw) -> p.distance(l) - lw / 2 }
                if (av > bestAv) { bestAv = av; bestT = t }
            }
            val rho = (bestAv - width(level + 1) / 2) * 0.72
            node.oculus = polar(bestT, c) to rho
            heads.add(Head(polar(bestT, c), rho, c, level))
        } else {
            leaves.add(node)
        }
        return node
    }

    private fun tref2(ci: Double) = polar(spr3 + 0.206 * chord2, ci)

    /** Squelette d'UN secteur (axe à l'angle 0) ; le meneau à −H vient du secteur voisin. */
    private fun sectorSkeleton(): List<Pair<LineString, Double>> {
        val l = mutableListOf<Pair<LineString, Double>>()
        l.add(line(listOf(polar(R_OC, H), polar(spr1, H))) to W1)
        for (nd in nodes) {
            l.add(line(nd.head) to nd.lw)
            if (nd.split) {
                l.add(line(listOf(polar(R_OC, nd.c), polar(nd.s2, nd.c))) to nd.childLw)
                val (c, rho) = nd.oculus!!
                l.add(circ(c, rho) to nd.childLw)
                l.add(foilOutline(c, rho * 0.86, 3, nd.c) to W3 * (if (nd.level == 0) 1.0 else 0.8))
            }
        }
        // anneau 2
        for ((i, ci) in lancet2Axes.withIndex()) {
            val right = ci + h2
            // sobre : meneau prolongé jusqu'au cercle extérieur
            l.add(line(listOf(polar(R_MID, right), polar(if (sober) R_OUT else spr3, right))) to (if (i == m2 - 1) W1 else W2))
            val (hd, _) = arch(polar(spr3, ci - h2), polar(spr3, right), 0.9)
            l.add(line(hd) to W2)
            l.add(foilOutline(tref2(ci), 0.177 * chord2, 3, ci) to W3)
            if (sober) continue   // sobre : pas de quadrilobe au bord
            val c = polar(rosR, right)
            l.add(circ(c, rosRadius) to W2)
            l.add(foilOutline(c, rosRadius * 0.85, 4, right + PI / 4) to W3)
        }
        return l
    }

    private fun fullSkeleton(): List<Pair<Geometry, Double>> {
        val o = Coordinate(0.0, 0.0)
        val l = mutableListOf<Pair<Geometry, Double>>(
            circ(o, R_OUT, 48 * 15) to W1 * 1.2, circ(o, R_OC, 48 * 5) to W1, circ(o, R_MID, 48 * 12) to W1
        )
        val sec = sectorSkeleton()
        for (i in 0 until N) for ((ln, w) in sec) l.add(rotate(ln, i * STEP) to w)
        l.add(foilOutline(o, R_CORE * 0.80, ocLobes, 0.0) to W2)
        if (ocCrown) {
            l.add(circ(o, R_CORE, 48 * 4) to W2)
            for (i in 0 until N) {
                val a = i * STEP
                l.add(line(listOf(polar(R_CORE, a + H), polar(ocS, a + H))) to W3 * 1.3)
                val (hd, _) = arch(polar(ocS, a - H), polar(ocS, a + H), 1.0)
                l.add(line(hd) to W3 * 1.3)
            }
        }
        return l
    }

    // ------------------------------------------------------------ classification

    private class Label(val p: Coordinate, val kind: String, val axis: Double)

    private val labels: List<Label> by lazy {
        val out = mutableListOf<Label>()
        for (h in heads) out.add(Label(h.center, "head_core${h.level}", h.axis))
        for (nd in leaves) out.add(Label(polar((R_OC + nd.s) / 2, nd.c), "sub_lancet", nd.c))
        for (ci in lancet2Axes) {
            out.add(Label(polar((R_MID + spr3) / 2, ci), "lancet2", ci))
            out.add(Label(tref2(ci), "h2_core", ci))
            if (!sober) out.add(Label(polar(rosR, ci + h2), "ros_core", ci + h2))
        }
        if (!sober) out.add(Label(polar(rosR, -H), "ros_core", -H))
        if (ocCrown) {
            out.add(Label(polar((R_CORE + ocS) / 2, 0.0), "oc_lancet", 0.0))
            out.add(Label(polar(R_OC - 0.01, H), "oc_spandrel", H))
        }
        out
    }

    /** Type et axe d'une ouverture ramenée dans le secteur 0 (angle local entre 0 et H). */
    private fun classify(g: Polygon): Pair<String, Double> {
        val c = g.centroid.coordinate
        if (hypot(c.x, c.y) < 0.01) return "oculus" to 0.0
        for (lb in labels) if (g.contains(pointAt(lb.p))) return lb.kind to lb.axis
        val rp = g.interiorPoint.coordinate
        val r = hypot(rp.x, rp.y)
        val a = atan2(rp.y, rp.x)
        for (h in heads) if (dist(rp, h.center) < h.rho) return "head_lune" to h.axis
        if (!sober) for (ax in lancet2Axes.map { it + h2 } + listOf(-H)) {
            if (dist(rp, polar(rosR, ax)) < rosRadius) return "ros_lune" to ax
        }
        if (r < R_MID) {
            val nd = root
            val region = GF.createPolygon((nd.head + listOf(polar(R_OC, nd.c + nd.w), polar(R_OC, nd.c - nd.w), nd.head[0])).toTypedArray())
            if (region.contains(pointAt(rp))) return "arch_spandrel" to a
            return "spandrel1" to a
        }
        return "spandrel2" to a
    }

    // ------------------------------------------------------------ construction

    /**
     * Oculus de la rosace sobre : un cœur rond (rôle core), puis une pièce
     * par lobe (rôle oc_in) — et non des rayons fins, qui faisaient une
     * « marguerite ». Ouverture centrale sans le centre : une pièce par lobe
     * (rôle oc_out).
     */
    private fun soberOculusPieces(op: Polygon): List<Pair<Polygon, String>> {
        val out = mutableListOf<Pair<Polygon, String>>()
        val o = pointAt(Coordinate(0.0, 0.0))
        val rest: Geometry
        val role: String
        if (op.contains(o)) {
            val core = o.buffer(0.30 * R_CORE, 48)
            for (p in polygonsOf(inter(core, op))) out.add(p to "core")
            rest = diff(op, core)
            role = "oc_in"
        } else {
            rest = op
            role = "oc_out"
        }
        for (k in 0 until ocLobes) {
            val a = 2 * PI * k / ocLobes
            for (g in polygonsOf(inter(rest, wedge(a - PI / ocLobes, a + PI / ocLobes)))) if (g.area > 1e-7) out.add(g to role)
        }
        return out
    }

    private fun oculusPieces(op: Polygon): List<Pair<Polygon, String>> {
        if (sober) return soberOculusPieces(op)
        val out = mutableListOf<Pair<Polygon, String>>()
        val o = pointAt(Coordinate(0.0, 0.0))
        val core = o.buffer(0.267 * R_CORE, 48)
        val ring = o.buffer(0.50 * R_CORE, 48)
        for (p in polygonsOf(inter(core, op))) out.add(p to "core")
        val ringZone = diff(ring, core)
        val outerZone = diff(op, ring)
        for (k in 0 until N) {
            val w = wedge(k * STEP - H, k * STEP + H)
            for ((zone, role) in listOf(ringZone to "oc_in", outerZone to "oc_out")) {
                val q = inter(inter(zone, op), w)
                for (g in polygonsOf(q)) if (g.area > 1e-7) out.add(g to role)
            }
        }
        return out
    }

    private fun images(g: Polygon, ang: Double): List<Pair<Polygon, Double>> {
        val m = mirrorX(g) as Polygon
        val out = mutableListOf<Pair<Polygon, Double>>()
        for (i in 0 until N) {
            val d = i * STEP
            out.add((rotate(g, d) as Polygon) to ang + d)
            out.add((rotate(m, d) as Polygon) to -ang + d)
        }
        return out
    }

    private fun build(): List<RosacePiece> {
        val sk = fullSkeleton()
        val stone = union(sk.map { (ln, w) -> ln.buffer(w / 2, 6) })
        val disc = pointAt(Coordinate(0.0, 0.0)).buffer(R_OUT, 48 * 15)
        val openings = diff(disc, stone)
        val ops = polygonsOf(openings).filter { it.area > 2e-5 }
        val result = mutableListOf<RosacePiece>()
        data class Rep(val g: Polygon, val kind: String, val axis: Double)
        val reps = LinkedHashMap<Pair<Long, Long>, Rep>()
        for (op in ops) {
            var c = op.centroid.coordinate
            if (hypot(c.x, c.y) < 0.01) {
                for ((q, role) in oculusPieces(op)) for (p in withoutHoles(q)) result.add(RosacePiece(p, "oculus", role, 0.0))
                continue
            }
            val a = atan2(c.y, c.x)
            val k = pyRound(a / STEP)
            var g = rotate(op, -k * STEP) as Polygon
            c = g.centroid.coordinate
            var la = atan2(c.y, c.x)
            if (la < 0) { g = mirrorX(g) as Polygon; la = -la }
            val key = pyRound(g.centroid.x * 1000) to pyRound(g.centroid.y * 1000)
            if (key in reps) continue
            var onAxis: Double? = null
            if (la < 0.2 * PI / 180) onAxis = 0.0
            else if (la > H - 0.2 * PI / 180) onAxis = H
            if (onAxis != null) g = symmetrize(g, onAxis)
            var (kind, ax) = classify(g)
            if (onAxis != null) ax = onAxis   // ouverture symétrique : son repère est l'axe lui-même
            reps[key] = Rep(g, kind, ax)
        }
        val seen = HashSet<Triple<Long, Long, String>>()
        for (rep in reps.values) {
            val spacing = LANCET_SPACING[rep.kind]
            val base: List<Pair<Polygon, String>> = when {
                // sobre : lancettes en panneaux (traverses), le reste d'une pièce
                sober && rep.kind == "lancet2" -> barPieces(rep.g, rep.axis, 0.11)
                sober && rep.kind == "sub_lancet" -> barPieces(rep.g, rep.axis, starPanelHeight)
                sober && spacing != null -> listOf(rep.g to "field0")
                spacing != null -> {
                    val fillet = if (rep.kind == "sub_lancet" || rep.kind == "lancet2") 0.012 else 0.0
                    lancetPieces(rep.g, rep.axis, spacing, fillet)
                }
                else -> listOf(rep.g to "plain")
            }
            for ((q0, role) in base) for (q in withoutHoles(q0)) {
                for ((g, ga) in images(q, rep.axis)) {
                    val cc = g.centroid.coordinate
                    val key = Triple(pyRound(cc.x * 1e4), pyRound(cc.y * 1e4), role)
                    if (!seen.add(key)) continue
                    result.add(RosacePiece(g, rep.kind, role, ga))
                }
            }
        }
        return result
    }

    // ------------------------------------------------------------ couleurs

    private fun parity(ang: Double): Int =
        if (!alternate) 0 else (floor(ang / STEP + 0.5).toLong().mod(N.toLong()) % 2).toInt()

    /**
     * Nuance plus claire ou plus foncée d'une couleur (f > 1 : plus clair).
     * Passe par un code hexadécimal, comme toutes les autres couleurs : un
     * ColorRGBa construit directement à partir de r, g, b était interprété
     * par OpenRNDR comme une couleur LINÉAIRE, donc affiché bien plus clair
     * (le grenat #6A1525 devenait un rose #AD516A, le gris violet #362B3F un
     * lilas #7F7288). Corrigé le 26 oct. 2026.
     */
    private fun shade(c: ColorRGBa, f: Double): ColorRGBa {
        fun ch(v: Double) = (min(1.0, v * f) * 255.0).roundToInt().coerceIn(0, 255)
        return ColorRGBa.fromHex(String.format("#%02X%02X%02X", ch(c.r), ch(c.g), ch(c.b)))
    }

    /** Couleur d'une pièce selon son type, son rôle et la parité de son secteur. */
    fun colorOf(kind: String, role: String, ang: Double, s: RosaceScheme): ColorRGBa {
        val par = parity(ang)
        if (role.startsWith("field")) {
            val t = role.last().digitToInt()
            return when (kind) {
                "arch_spandrel" -> if (t == 0 || !s.shadedFields) s.petal else shade(s.petal, 0.88)
                "spandrel1" -> if (t == 0 || !s.shadedFields) s.innerSpandrel else shade(s.innerSpandrel, 1.15)
                "lancet2" -> if ((t + par) % 2 == 0) s.outerField.first else s.outerField.second
                else -> if ((t + par) % 2 == 0) s.innerField.first else s.innerField.second
            }
        }
        if (role.startsWith("fillet")) return if (role.last() == '0') s.fillet.first else s.fillet.second
        if (role == "core") return s.core
        if (role == "oc_in") return s.oculusInner
        if (role == "oc_out") return s.oculusOuter
        if (kind == "oc_lancet") return s.oculusOuter
        if (kind == "oc_spandrel") return s.oculusInner
        if (kind.startsWith("head_core") || kind == "ros_core" || kind == "h2_core") {
            // trèfles et quadrilobes : couleurs alternées d'un secteur à l'autre
            // (et d'un niveau du remplage à l'autre) ; ceux posés sur un meneau
            // entre deux secteurs prennent la première couleur
            val a = ang - floor(ang / STEP + 0.5) * STEP
            if (abs(abs(a) - H) < 1e-3) return s.foil.first
            val lv = if (kind.startsWith("head_core")) kind.last().digitToInt() else 0
            val idx = if (alternate) (par + lv) % 2 else lv % 2
            return if (idx == 0) s.foil.first else s.foil.second
        }
        if (kind == "head_lune" || kind == "ros_lune") return s.lune
        if (kind == "arch_spandrel") return s.petal
        if (kind == "spandrel1") return s.innerSpandrel
        if (kind == "spandrel2") return s.outerSpandrel
        return s.plain
    }

    /**
     * Couleur d'une pièce de la rosace médiévale sobre (dessin A), d'après
     * une palette par rôles. Réglages validés sur le prototype (design_A2,
     * couronne enrichie, 1er nov. 2026) :
     * - centre : cœur de l'oculus IVOIRE (centre.first), lobes autour en
     *   rose très pâle (veryPale), pour éviter l'effet « marguerite » ;
     * - étoile (sous-lancettes) : middle, alterné d'un panneau et d'un
     *   secteur à l'autre ; pétales : accent ; fonds entre les grandes
     *   lancettes : deepBig (éclairci d'un cran) ;
     * - couronne enrichie : chaque lancette en trois bandes, middle.first au
     *   pied, puis outer.second ou accent (selon la parité du secteur), et
     *   outer.first en tête ; petits écoinçons du bord accent / deepBig ;
     * - trèfles : tous de la couleur gold de la palette ; lunules : deep ;
     * - pas de croix blanche dans les axes (jugée artificielle).
     */
    /** Étiquette d'une pièce du dessin A pour RosacePalette.overrides ; null
     *  pour les pièces sans étiquette (autres que ci-dessous). */
    fun medievalTag(p: RosacePiece): String? {
        val c = p.polygon.centroid.coordinate
        val rr = hypot(c.x, c.y)
        return when (p.kind) {
            "lancet2" -> if (rr < 0.70) "lancet2.inner" else if (rr < 0.82) "lancet2.middle" else "lancet2.head"
            "sub_lancet" -> "sub_lancet." + p.role
            "oc_lancet", "arch_spandrel", "head_lune", "spandrel2" -> p.kind
            // oculus : « oculus.core », « oculus.oc_in », « oculus.oc_out » (violet A, 30 nov. 2026)
            "oculus" -> "oculus." + p.role
            "spandrel1" -> if (rr < 0.4) "spandrel1.inner" else "spandrel1.outer"
            "h2_core" -> "h2_core"
            else -> if (p.kind.startsWith("head_core")) "head_core" else null
        }
    }

    /** Qualificatif de lumière d'une pièce du dessin A : « #lit » si la pièce
     *  est tournée vers la lumière du rendu (haut gauche, GlassStyle.lightDirection ;
     *  orientation par défaut de la rosace, −90°), « #shade » à l'opposé, rien
     *  entre les deux (seuil ±0,6). Utilisé par NOEL_A (11 nov. 2026). */
    /** Qualificatif du dégradé des lancettes rayonnantes (gradLancets). Le
     *  haut de la rosace est la direction +x (voir rosaceDirectionalLight). */
    private fun gradQualifier(p: RosacePiece, mode: Int): String {
        val c = p.polygon.centroid.coordinate
        var deg = Math.toDegrees(atan2(c.y, c.x)); if (deg < 0) deg += 360.0
        val n = if (mode == 1) floor(min(deg, 360.0 - deg) / 15.0).toInt().coerceIn(0, 11)
        else floor(deg / 15.0).toInt().coerceIn(0, 23)
        return "#g" + n.toString().padStart(2, '0')
    }

    /** Couleur imposée par crownQualifiers : « #gNN », puis « #axe », puis
     *  « #odd » ; null si la palette n'en définit aucune pour cette pièce. */
    private fun crownOverride(p: RosacePiece, tag: String, pal: RosacePalette): ColorRGBa? {
        val c = p.polygon.centroid.coordinate
        var deg = Math.toDegrees(atan2(c.y, c.x)); if (deg < 0) deg += 360.0
        pal.overrides[tag + gradQualifier(p, 1)]?.let { return it }
        val m = deg % 90.0
        if (min(m, 90.0 - m) < 15.0) pal.overrides[tag + "#axe"]?.let { return it }
        if (floor(deg / 15.0).toInt() % 2 == 1) pal.overrides[tag + "#odd"]?.let { return it }
        return null
    }

    /** Lobes et lunules (étape 42 rose, 7 déc. 2026, avec crownQualifiers ;
     *  étendu aux 12 pétales autour de l'oculus, oc_lancet, à l'étape 44) :
     *  qualificatifs par lobe entier, les deux moitiés d'un lobe recevant la
     *  même couleur. k = numéro du lobe (0 en haut, de 30° en 30°). « #lN »
     *  (N = 0 en haut à 6 en bas, symétrique gauche / droite), puis « #axe »
     *  (lobes 0, 3, 6, 9 : la croix), puis « #odd » (k impair). null si la
     *  palette ne définit aucune de ces clés. */
    private fun lobeOverride(p: RosacePiece, tag: String, pal: RosacePalette): ColorRGBa? {
        val c = p.polygon.centroid.coordinate
        var deg = Math.toDegrees(atan2(c.y, c.x)); if (deg < 0) deg += 360.0
        val k = ((deg / 30.0).roundToInt()) % 12
        pal.overrides[tag + "#l" + min(k, 12 - k)]?.let { return it }
        if (k % 3 == 0) pal.overrides[tag + "#axe"]?.let { return it }
        if (k % 2 == 1) pal.overrides[tag + "#odd"]?.let { return it }
        return null
    }

    /** Qualificatif de la croix graduée des lancettes rayonnantes (crossQualifiers). */
    private fun crossQualifier(p: RosacePiece): String {
        val c = p.polygon.centroid.coordinate
        var deg = Math.toDegrees(atan2(c.y, c.x)); if (deg < 0) deg += 360.0
        val m = deg % 90.0
        val d = min(m, 90.0 - m)
        return if (d < 15.0) "#axe" else if (d < 30.0) "#mid" else "#diag"
    }

    /** Qualificatif de l'alternance en tourbillon (twistQualifiers). */
    private fun twistQualifier(p: RosacePiece, tag: String): String? {
        val c = p.polygon.centroid.coordinate
        var deg = Math.toDegrees(atan2(c.y, c.x)); if (deg < 0) deg += 360.0
        if (tag == "oc_lancet") {
            val k = Math.floorMod((deg / 30.0).roundToInt(), 3)
            if (k == 0) return "#axe"
            val flip = sin(Math.toRadians(2 * deg)) < 0
            return if ((k == 1) != flip) "#tw" else null
        }
        val bay = floor(deg / 30.0) * 30.0 + 15.0
        val right = deg > bay
        val flip = sin(Math.toRadians(2 * bay)) < 0
        return if (right != flip) "#tw" else null
    }

    private fun lightQualifier(p: RosacePiece): String {
        val c = p.polygon.centroid.coordinate
        val a = atan2(c.y, c.x)
        val t = (cos(a) - 0.35 * sin(a)) / hypot(1.0, 0.35)
        return if (t > 0.6) "#lit" else if (t < -0.6) "#shade" else ""
    }

    fun medievalColorOf(p: RosacePiece, pal: RosacePalette): ColorRGBa {
        val kind = p.kind
        val role = p.role
        val par = parity(p.angle)
        // couleurs imposées par étiquette (palettes qui en définissent ;
        // "spandrel2" est traité plus bas, comme avant)
        if (pal.crownQualifiers && pal.overrides.isNotEmpty()) medievalTag(p)?.let { t ->
            if (t.startsWith("lancet2") || t == "spandrel2") crownOverride(p, t, pal)?.let { return it }
            if (t == "arch_spandrel" || t == "head_lune" || t == "oc_lancet") lobeOverride(p, t, pal)?.let { return it } }
        if (pal.gradLancets != 0 && pal.overrides.isNotEmpty()) medievalTag(p)?.let { t ->
            if (t.startsWith("sub_lancet") || t == "spandrel1.outer") pal.overrides[t + gradQualifier(p, pal.gradLancets)]?.let { return it } }
        if (pal.twistQualifiers && pal.overrides.isNotEmpty()) medievalTag(p)?.let { t ->
            if (t == "oc_lancet" || t.startsWith("sub_lancet"))
                (if (pal.crossQualifiers && t.startsWith("sub_lancet")) crossQualifier(p) else twistQualifier(p, t))
                    ?.let { q -> pal.overrides[t + q]?.let { return it } } }
        if (pal.altQualifiers && pal.overrides.isNotEmpty() && kind != "spandrel2") medievalTag(p)?.let { t ->
            if (floor(Math.toDegrees(p.angle) / 30.0 + 0.5).toLong().mod(2L) == 1L) pal.overrides[t + "#alt"]?.let { return it } }
        if (pal.overrides.isNotEmpty() && kind != "spandrel2") medievalTag(p)?.let { t ->
            pal.overrideOf(t + lightQualifier(p))?.let { return it } }
        if (kind == "lancet2") {
            val c = p.polygon.centroid.coordinate
            val rr = hypot(c.x, c.y)
            return when {
                rr < 0.70 -> pal.middle.first
                rr < 0.80 -> if (par == 0) pal.outer.second else pal.accent
                else -> pal.outer.first
            }
        }
        if (kind == "spandrel2") return pal.overrideOf("spandrel2" + lightQualifier(p)) ?: (if (par == 0) pal.accent else pal.deepBig)
        if (role.startsWith("field")) {
            val t = role.last().digitToInt()
            return when (kind) {
                "arch_spandrel" -> if (t == 0) pal.accent else shade(pal.accent, 0.88)
                "spandrel1" -> if (t == 0) pal.deepBig else shade(pal.deepBig, 1.15)
                else -> if ((t + par) % 2 == 0) pal.middle.first else pal.middle.second
            }
        }
        if (role == "core") return pal.centre.first
        if (role == "oc_in") return pal.veryPale
        if (role == "oc_out") return pal.centre.second
        if (kind == "oc_spandrel") return pal.veryPale
        // trèfles : tous de la couleur gold de la palette (l'alternance or et
        // ivoire du prototype a été écartée le 2 nov. 2026, moins harmonieuse)
        if (kind.startsWith("head_core") || kind == "h2_core") return pal.gold
        if (kind == "arch_spandrel") return pal.accent
        if (kind == "spandrel1") return pal.deepBig
        return pal.deep   // lunules et autres pièces
    }

    /** Les pièces de verre (rayon 1, axe du secteur 0 sur l'angle 0).
     *  Déclarée en dernier : construite une fois tout le reste initialisé. */
    val pieces: List<RosacePiece> = build()
}

// ---------------------------------------------------------------------------
// Dégradé bord → cœur et lumière directionnelle (palette mariale, 16 nov. 2026)
// ---------------------------------------------------------------------------

/** Lumière directionnelle d'une pièce de rosace (haut gauche → bas droite,
 *  comme GlassStyle.lightDirection) : clarté OKLab seule, teinte et
 *  saturation inchangées. amount : en centièmes de clarté au bord de la
 *  rosace (20 = ±0,20 environ, plus clair en haut à gauche, plus sombre en
 *  bas à droite) ; 0 au centre. Même calcul que RosacePalette.lightAmount,
 *  partagé avec VitrailConfig.rosaceLight. */
/** Couleur imposée par un qualificatif symétrique (RosacePalette.symQualifiers) :
 *  « étiquette#axe|#mid|#diag », puis « étiquette#in|#out » ; null sinon. */
/** Teinte d'une pièce dans un dégradé vertical (voir RosacePalette.ringGradient) :
 *  haut (+x) = premier élément, bas = dernier, symétrique gauche / droite. */
fun ringGradientColor(g: List<ColorRGBa>, polygon: Polygon): ColorRGBa {
    val c = polygon.centroid.coordinate
    var deg = Math.toDegrees(atan2(c.y, c.x)); if (deg < 0) deg += 360.0
    val t = min(deg, 360.0 - deg) / 180.0 * (g.size - 1)
    val i = floor(t).toInt().coerceIn(0, g.size - 1)
    val j = (i + 1).coerceAtMost(g.size - 1)
    return OkLab.mix(g[i], g[j], t - i)
}

fun symmetricOverride(pal: RosacePalette, role: String, polygon: Polygon): ColorRGBa? {
    val c = polygon.centroid.coordinate
    val r = hypot(c.x, c.y)
    if (r < 1e-9) return null
    val tag = role.substringAfter('@', role)
    val d = ((Math.toDegrees(atan2(c.y, c.x)) % 90.0 + 90.0) % 90.0).let { min(it, 90.0 - it) }
    val ang = if (d < 20.0) "#axe" else if (d < 40.0) "#mid" else "#diag"
    val ray = if (r < 0.62) "#in" else "#out"
    return pal.overrides[tag + ang] ?: pal.overrides[tag + ray]
}

fun rosaceDirectionalLight(col: ColorRGBa, polygon: Polygon, amount: Double, skew: Double = 0.35, shadow: Double = 1.0): ColorRGBa {
    if (amount == 0.0) return col
    val c = polygon.centroid.coordinate
    val k = hypot(1.0, skew)
    // skew 0,35 (réglage historique) : la lumière vient surtout du haut, un peu
    // de la gauche (mesuré le 27 nov. 2026 : les pétales se rangent en deux
    // paires, haut et bas) ; skew 1,0 : vraie diagonale depuis le haut à gauche.
    val s = c.x / k - skew * c.y / k            // −1 (bas droite) … +1 (haut gauche)
    // shadow : part de l'assombrissement gardée du côté de l'ombre (1 = lumière
    // symétrique, historique ; 0 = le côté éclairé s'éclaircit, l'ombre ne
    // s'assombrit pas ; violet C2, étape 18, 29 nov. 2026).
    return OkLab.lighten(col, amount * (if (s < 0) s * shadow else s) / 100.0)
}

/** Lumière directionnelle ajoutée après coup à toutes les pièces d'une rosace
 *  dont les couleurs ne viennent pas d'une RosacePalette (C2 noire,
 *  rosace rayonnante). Voir VitrailConfig.rosaceLight. */
fun applyRosaceLight(guide: RosaceGuide, cellColors: MutableList<ColorRGBa>, amount: Double) {
    if (amount == 0.0) return
    for (i in cellColors.indices) {
        val p = guide.unitPieces.getOrNull(i) ?: continue
        cellColors[i] = rosaceDirectionalLight(cellColors[i], p.polygon, amount)
    }
}

/** Couleur d'une pièce : couleur de base (colorIn appliquée à la palette),
 *  puis, si la palette le demande, glissement vers la palette du cœur et
 *  lumière directionnelle (voir RosacePalette.inner et .lightAmount). Pour
 *  toutes les autres palettes, renvoie exactement colorIn(palette). */
/** Teinte du verre en fonction de sa clarté OKLab (violet C2, étape 11,
 *  27 nov. 2026) : hueDark jusqu'à lDark, hueLight à partir de lLight,
 *  interpolation linéaire entre les deux ; la saturation et la clarté ne
 *  changent pas. Sert à ce qu'un violet éclairé tende vers un blanc froid
 *  plutôt que vers le lilas. */
data class HueRamp(val lDark: Double = 0.40, val hueDark: Double = 300.0,
                   val lLight: Double = 0.90, val hueLight: Double = 280.0,
                   /** Étape 12 : sous lDark, la couleur reste intacte (la teinte de
                    *  départ est celle de la pièce, pas hueDark). */
                   val keepBelow: Boolean = false,
                   /** Étape 12 : saturation visée à lLight (null = inchangée) ;
                    *  interpolée de la saturation de la pièce à cette valeur. */
                   val chromaLight: Double? = null)

fun hueRampColor(col: ColorRGBa, r: HueRamp): ColorRGBa {
    val x = OkLab.toLab(col)
    val t = ((x[0] - r.lDark) / (r.lLight - r.lDark)).coerceIn(0.0, 1.0)
    if (r.keepBelow && t == 0.0) return col
    val ch0 = hypot(x[1], x[2])
    val h0 = if (r.keepBelow) Math.toDegrees(atan2(x[2], x[1])) else r.hueDark
    val dh = ((r.hueLight - h0 + 540.0) % 360.0) - 180.0
    val h = Math.toRadians(h0 + dh * t)
    val ch = r.chromaLight?.let { ch0 + (min(ch0, it) - ch0) * t } ?: ch0
    return OkLab.fromLab(x[0], ch * cos(h), ch * sin(h))
}

/** Or éclairé : clarté selon la même direction que rosaceDirectionalLight,
 *  teinte tournée de hueShift degrés dans l'ombre (proportionnellement). */
/** Couleur d'or (teinte OKLab 50–110°, saturation > 0,08) : or soutenu, or
 *  chaud ; jamais l'ivoire ni les violets (violet A, 30 nov. 2026). */
fun estOr(col: ColorRGBa): Boolean {
    val x = OkLab.toLab(col)
    val h = Math.toDegrees(atan2(x[2], x[1])).let { if (it < 0) it + 360 else it }
    return hypot(x[1], x[2]) > 0.08 && h in 50.0..110.0
}

fun goldLitColor(col: ColorRGBa, polygon: Polygon, amount: Double, hueShift: Double, skew: Double = 0.35, shadow: Double = 1.0): ColorRGBa {
    val c = polygon.centroid.coordinate
    val k = hypot(1.0, skew)
    val s = c.x / k - skew * c.y / k
    val x = OkLab.toLab(col)
    val ch = hypot(x[1], x[2])
    val h = atan2(x[2], x[1]) + (if (s < 0) Math.toRadians(hueShift * -s) else 0.0)
    val sl = if (s < 0) s * shadow else s
    return OkLab.fromLab((x[0] + amount * sl / 100.0).coerceIn(0.0, 1.0), ch * cos(h), ch * sin(h))
}

/** Petit polygone-repère du quart du disque où se trouve une pièce (les
 *  quatre pétales de la C2 sont chacun dans un quart) : sert de clé commune
 *  pour faire varier un pétale entier d'un seul bloc. */
fun petalQuarter(polygon: Polygon): Polygon {
    val c = polygon.centroid.coordinate
    val qx = if (c.x >= 0) 0.5 else -0.5
    val qy = if (c.y >= 0) 0.5 else -0.5
    return GeometryFactory().createPolygon(arrayOf(Coordinate(qx - 0.01, qy - 0.01), Coordinate(qx + 0.01, qy - 0.01),
        Coordinate(qx + 0.01, qy + 0.01), Coordinate(qx - 0.01, qy + 0.01), Coordinate(qx - 0.01, qy - 0.01)))
}

/** Petit polygone-repère placé au centre d'une pièce replié dans le quart
 *  positif (|x|, |y|, arrondis au millionième) : les pièces correspondantes des
 *  quatre pétales de la C2 (symétrie d'ordre 4 et miroirs) ont la même clé. */
fun foldedPetalPoint(polygon: Polygon): Polygon {
    val c = polygon.centroid.coordinate
    val qx = Math.round(abs(c.x) * 1e6) / 1e6
    val qy = Math.round(abs(c.y) * 1e6) / 1e6
    return GeometryFactory().createPolygon(arrayOf(Coordinate(qx - 0.001, qy - 0.001), Coordinate(qx + 0.001, qy - 0.001),
        Coordinate(qx + 0.001, qy + 0.001), Coordinate(qx - 0.001, qy + 0.001), Coordinate(qx - 0.001, qy - 0.001)))
}

/** Écart de saturation déterministe propre à une pièce (−1 … +1 × fraction). */
fun pieceChromaColor(col: ColorRGBa, polygon: Polygon, fraction: Double): ColorRGBa {
    val c = polygon.centroid.coordinate
    val v = sin(c.x * 269.5 + c.y * 183.3) * 43758.5453
    val k = 1.0 + fraction * ((v - floor(v)) * 2 - 1)
    val x = OkLab.toLab(col)
    return OkLab.fromLab(x[0], x[1] * k, x[2] * k)
}


/** Écart de clarté déterministe propre à une pièce (−1 … +1 × amount points). */
fun pieceVariationColor(col: ColorRGBa, polygon: Polygon, amount: Double): ColorRGBa {
    val c = polygon.centroid.coordinate
    val v = sin(c.x * 127.1 + c.y * 311.7) * 43758.5453
    return OkLab.lighten(col, amount * ((v - floor(v)) * 2 - 1) / 100.0)
}

fun rosacePieceColor(palette: RosacePalette, polygon: Polygon, colorIn: (RosacePalette) -> ColorRGBa): ColorRGBa {
    var col = colorIn(palette)
    val inner = palette.inner
    if (inner == null && palette.lightAmount == 0.0 && palette.lightnessFloor == null) return col
    if (col == palette.gold) return col
    val c = polygon.centroid.coordinate
    if (inner != null) {
        val r = hypot(c.x, c.y)
        var w = ((palette.gradientStart - r) / (palette.gradientStart - palette.gradientEnd)).coerceIn(0.0, 1.0)
        if (palette.gradientSmooth) w = w * w * (3 - 2 * w)
        col = OkLab.mix(col, colorIn(inner), w)
    }
    if (palette.lightAmount != 0.0 && !(palette.unlitCross && col == palette.cross)) {
        val amount = palette.crownLight?.takeIf { hypot(c.x, c.y) > 0.58 } ?: palette.lightAmount
        col = rosaceDirectionalLight(col, polygon, amount, palette.lightSkew, palette.lightShadow)
    }
    palette.lightnessFloor?.let { f ->
        val lab = OkLab.toLab(col)
        val knee = 0.30
        if (lab[0] < knee) {
            val l = knee - (knee - lab[0]) * (knee - f) / (knee - 0.10)
            col = OkLab.fromLab(l, lab[1], lab[2])
        }
    }
    return col
}

/** Texture du verre d'une pièce de rosace, en multiple de celle de la
 *  recette (GlassStyle.textureStrength et streakStrength) : 1,0 partout, sauf
 *  le disque « hostie » (étiquette « host », rosace C2), dont le verre doit
 *  rester presque uni (brief du 17 nov. 2026 au soir). Voir Renderer.kt. */
const val HOST_TEXTURE_SCALE = 0.3

fun rosaceTextureScale(role: String): Double =
    if (role.substringAfter('@', "").substringBefore('#') == "host") HOST_TEXTURE_SCALE else 1.0

/** Conversions sRGB ↔ OKLab (Björn Ottosson, 2020). Les couleurs produites
 *  sont arrondies à 8 bits, comme les aperçus qui ont servi au choix. */
object OkLab {
    private fun lin(c: Double) = if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    private fun gam(c: Double) = if (c <= 0.0031308) 12.92 * c else 1.055 * Math.pow(c, 1 / 2.4) - 0.055
    private fun hex8(c: ColorRGBa) = ColorRGBa.fromHex("#%02X%02X%02X".format(
        (c.r * 255).roundToInt(), (c.g * 255).roundToInt(), (c.b * 255).roundToInt()))
    fun toLab(col: ColorRGBa): DoubleArray {
        val q = hex8(col)
        val r = lin(q.r); val g = lin(q.g); val b = lin(q.b)
        val l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
    }
    fun fromLab(L: Double, a: Double, bb: Double): ColorRGBa {
        val l = Math.pow(L + 0.3963377774 * a + 0.2158037573 * bb, 3.0)
        val m = Math.pow(L - 0.1055613458 * a - 0.0638541728 * bb, 3.0)
        val s = Math.pow(L - 0.0894841775 * a - 1.2914855480 * bb, 3.0)
        val r = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        val g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        val b = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
        fun to8(v: Double) = (gam(max(0.0, v)).coerceIn(0.0, 1.0) * 255).roundToInt()
        return ColorRGBa.fromHex("#%02X%02X%02X".format(to8(r), to8(g), to8(b)))
    }
    fun mix(a: ColorRGBa, b: ColorRGBa, w: Double): ColorRGBa {
        val x = toLab(a); val y = toLab(b)
        return fromLab(x[0] * (1 - w) + y[0] * w, x[1] * (1 - w) + y[1] * w, x[2] * (1 - w) + y[2] * w)
    }
    fun lighten(col: ColorRGBa, dL: Double): ColorRGBa {
        val x = toLab(col)
        return fromLab((x[0] + dL).coerceIn(0.0, 1.0), x[1], x[2])
    }
}
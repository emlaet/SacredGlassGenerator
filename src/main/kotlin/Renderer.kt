import org.openrndr.color.ColorRGBa
import org.openrndr.draw.BlendMode
import org.openrndr.draw.Drawer
import org.openrndr.draw.isolated
import org.openrndr.draw.isolatedWithTarget
import org.openrndr.math.Vector2
import kotlin.random.Random

// --------------------------------------------------
// RENDU — assemblage des 5 systèmes
// --------------------------------------------------

/**
 * Une "recette" complète de vitrail : tout ce qu'il faut pour
 * reproduire exactement une œuvre. Même config (même seed, mêmes
 * systèmes, mêmes réglages) = même image, à n'importe quelle
 * résolution.
 *
 * Première ébauche des futures recettes du projet : pour l'instant,
 * la config est construite dans TemplateProgram.kt ; à terme, des
 * recettes nommées pourront être définies à l'avance (une par style
 * ou par saison) et simplement choisies.
 *
 * Les valeurs en PIXELS ABSOLUS (leadStyle.width,
 * leadStyle.highlightOffset, curvatureAmount) sont données pour la
 * largeur de référence de l'aperçu (768 px) : renderVitrail() les
 * multiplie par pixelScale pour les exports plus grands.
 */
data class VitrailConfig(
    val seed: Int,
    val numberOfSites: Int,

    // Système 1 et 2 — à échanger ENSEMBLE (voir TemplateProgram.kt)
    val compositionSystem: CompositionSystem,
    val segmentationSystem: SegmentationSystem,

    // Système 3 — Palette
    val paletteSystem: PaletteSystem,
    /** Teintes forcées des bras de la croix (ignorées hors RadiantCross). */
    val crossArmShades: List<ColorRGBa>,
    /** Teintes forcées du médaillon de la croix (ignorées hors RadiantCross). */
    val crossMedallionShades: List<ColorRGBa>,

    // Système 4 — Plomb
    val leadSystem: LeadSystem,
    val leadStyle: LeadStyle,

    // Système 5 — Verre
    val glassSystem: GlassSystem,
    val glassStyle: GlassStyle,

    // Géométrie des arêtes et fond de l'aperçu
    val curvatureAmount: Double,
    val backgroundColor: ColorRGBa,

    // Ange rayonnant (ignorés hors RadiantAngel). En dernier, avec des
    // valeurs par défaut, pour ne rien changer aux recettes existantes.

    /** Teintes forcées du médaillon de poitrine de l'ange : à régler sur
     *  la teinte sombre de la saison (seasonalMedallionShades de la
     *  palette liturgique active — voir TemplateProgram.kt). */
    val angelChestShades: List<ColorRGBa> = LiturgicalPalettes.ORDINAIRE.seasonalMedallionShades,
    /** Teintes forcées de la tête de l'ange (blanc cassé par défaut). */
    val angelHeadShades: List<ColorRGBa> = LiturgicalPalettes.ANGEL_HEAD_SHADES,
    /** Teintes forcées du nimbe de l'ange (or par défaut). */
    val angelHaloShades: List<ColorRGBa> = LiturgicalPalettes.ANGEL_HALO_SHADES,
    /** Teintes forcées de la robe et du cou de l'ange (ivoire doré par défaut). */
    val angelRobeShades: List<ColorRGBa> = LiturgicalPalettes.ANGEL_ROBE_SHADES,
    /** Teintes forcées des ailes de l'ange (blanc cassé par défaut). */
    val angelWingShades: List<ColorRGBa> = LiturgicalPalettes.ANGEL_WING_SHADES,

    /** Format d'impression (taille réelle en mm et résolution) : taille de
     *  l'export et cadre de la composition — null = export 3600 × 2700 px
     *  (4:3). Voir PrintFormat.kt. */
    val printFormat: PrintFormat? = null,

    /** Couleurs de la rosace (ignorées hors RosaceGuide) — voir
     *  RosaceSchemes, Rosace.kt. */
    val rosaceScheme: RosaceScheme = RosaceSchemes.CATHEDRALE,

    /** Palette par rôles des nouveaux dessins de rosace (rosace médiévale
     *  sobre ; ignorée par la rosace rayonnante, qui suit rosaceScheme) —
     *  voir RosacePalettes, Rosace.kt. */
    val rosacePalette: RosacePalette = RosacePalettes.ROUGE_A,

    /** Rosace en VERRE CLAIR (ornement en verre imprimé en UV opaque) : seuls
     *  la pierre et les plombs sont dessinés ; les pièces restent vides,
     *  transparentes à l'export (le verre du support se voit à travers) et de
     *  la couleur du fond (backgroundColor) dans l'aperçu. Ignoré hors
     *  RosaceGuide. Aucun effet sur la génération ni sur les tirages. */
    val rosaceClearGlass: Boolean = false,

    /** Rosace C2 noire : variante (C2Noir.kt) qui fixe les couleurs, les
     *  matières et la couleur des plombs de la rosace C2 ; null = palettes
     *  habituelles (rosacePalette). Ignorée hors RosaceGuide. Aucun tirage.
     *  Recette complète de la collection : C2Noire.recette (C2Noir.kt). */
    val c2Noir: C2NoirVariant? = null,

    /** Verre noir traversé par la lumière (brief du 23 nov. 2026) : facteur
     *  de transmission maximal du verre SOMBRE (2,0 = diffusion au cœur des
     *  pièces et irrégularités internes deux fois plus marquées ; voir
     *  GlassStyle.darkGlassTransmission). Chaque pièce reçoit un facteur
     *  selon la clarté de son verre (darkGlassFactor) : maximal pour le verre
     *  très sombre, 1,0 pour le verre clair. null = verre actuel, partout. */
    val darkGlassTransmission: Double? = null,

    /** Rosaces : largeur minimale des plombs fins (joints entre pièces,
     *  nervures), en multiple de leadStyle.width (C2 noire, 23 nov. 2026 :
     *  à 0,6 ils se lisaient comme des traits de plume). null = hiérarchie
     *  du dessin inchangée. */
    val minFineLeadFactor: Double? = null,

    /** Rosaces : épaisseur de tous les plombs fins (entre les pièces), en
     *  multiple de leadStyle.width ; les plombs structurels ne changent pas.
     *  null = épaisseur du dessin. Renseignée par la palette (RosacePalette.
     *  fineLeadFactor, Noël C2) si la recette ne la fixe pas. (Remplace le
     *  10 déc. 2026 les deux réglages par catégorie fineLeadJointFactor et
     *  fineLeadNervureFactor, qui n'ont jamais servi avec des valeurs
     *  différentes.) */
    val fineLeadFactor: Double? = null,

    /** Verre noir traversé par la lumière : variation de la transmission d'une
     *  pièce à l'autre (0,25 = ±25 %), déterministe (fonction de l'indice de la
     *  pièce, sans tirage aléatoire) : certaines pièces montrent un peu plus
     *  la différence entre leur centre et leurs bords. null = aucune. */
    val transmissionVariation: Double? = null,

    /** Modèle optique du verre (phase 18, voir GlassOptics dans Glass.kt) ;
     *  null = rendu actuel. */
    val glassOptics: GlassOptics? = null,

    /** Diffusion de la lumière dans la masse du verre, sans jamais traverser
     *  les plombs (phase 19, voir GlassDiffusion.kt) ; null = rendu actuel. */
    val glassDiffusion: GlassDiffusion? = null,

    /** Phase 22 : réglages par rôle de pièce de rosace (voir PieceTweak) ;
     *  vide = rendu actuel. */
    val pieceTweaks: Map<String, PieceTweak> = emptyMap(),
    /** Phase 22 : soudures aux croisements des plombs (RosaceDetails.kt). */
    val leadJoints: LeadJoints? = null,
    /** Rosace : plombs épais terminés par une extrémité droite là où ils
     *  s'arrêtent sur un plomb plus fin (l'extrémité ronde débordait, par
     *  exemple dans l'hostie de C2). false = rendu antérieur. Phase 24 ter. */
    val trimLeadEnds: Boolean = false,
    /** Rosaces : lumière directionnelle (haut gauche → bas droite), pour
     *  TOUTES les rosaces (médiévale, amandes, étoilée, contemporaines, C2
     *  noire, rayonnante, dessins futurs). En centièmes de clarté OKLab au
     *  bord (20 = environ ±0,20 ; 0 = aucune). null = la lumière propre à la
     *  palette (RosacePalette.lightAmount : 20 pour MARIAL_C2 et VERT_C2, 24
     *  pour les mariales A/B1/B2, 0 pour les autres). Une valeur remplace
     *  celle de la palette ; pour la C2 noire et la rosace rayonnante (qui
     *  n'ont pas de RosacePalette), elle s'ajoute à leurs couleurs. */
    val rosaceLight: Double? = null
)

/** Phase 22 : réglage d'un rôle de pièce de rosace, appliqué au moment du
 *  dessin du verre (après la palette). Chaque champ null ou neutre laisse
 *  le rendu inchangé. */
data class PieceTweak(
    /** Couleur imposée (remplace celle de la palette). */
    val color: String? = null,
    /** Échelle de texture imposée (1,0 = texture normale ; hostie : 0,3). */
    val textureScale: Double? = null,
    /** Multiplicateur de l'amplitude d'épaisseur (modèle optique). */
    val thicknessScale: Double = 1.0,
    /** Épaisseur orientée vers le centre de la rosace : la pièce est plus
     *  épaisse, donc plus sombre, du côté du centre. */
    val thicknessInward: Boolean = false,
    /** Ne s'applique qu'aux pièces dont la couleur a une clarté OKLab au
     *  plus égale à ce seuil (null = toutes). */
    val maxLightness: Double? = null
)

// Toute la génération (Composition → Segmentation → Palette →
// Plomb → Verre) et le dessin sont regroupés dans cette fonction,
// plutôt que calculés une seule fois au démarrage. Nécessaire pour
// l'export haute résolution : on ne peut pas se contenter d'agrandir
// l'image déjà calculée à 768×576
// (le plomb, la courbure des arêtes, la taille des cellules sont
// tous définis en PIXELS ABSOLUS — les ré-agrandir sans
// régénérer la géométrie donnerait un plomb relativement plus
// fin, une courbure relativement plus plate, etc. à haute
// résolution). À la place, on régénère tout le motif à la
// résolution cible avec le MÊME seed (donc le même dessin), et
// on multiplie les paramètres en pixels absolus par pixelScale
// pour garder les mêmes proportions relatives.
//
// canvasWidth/canvasHeight : dimensions cibles (aperçu ou export).
// pixelScale : rapport entre canvasWidth et la largeur de
// référence (768) — 1.0 pour l'aperçu, >1.0 pour un export plus
// grand. S'applique à tout ce qui est défini en pixels absolus
// (épaisseur du plomb, curvatureAmount) ; tout ce qui est déjà relatif
// (ratios, poids, fréquences de bruit du shader en uv 0–1) n'a
// besoin d'aucun ajustement et s'adapte de lui-même.
//
// Les tirages aléatoires (composition, segmentation, palette, etc.)
// sont faits par generateVitrail, plus bas dans ce fichier ;
// renderVitrail ne fait que dessiner.
/** Réglages de rendu portés par la palette de rosace (RosacePalette.
 *  glassTexture, fineLeadFactor ; Noël C2, 1er déc. 2026) : ils ne
 *  s'appliquent que si la recette ne les fixe pas déjà. Sans eux (toutes les
 *  autres palettes), la recette est inchangée. */
fun VitrailConfig.avecReglagesDePalette(): VitrailConfig {
    var c = this
    rosacePalette.glassTexture?.let { t ->
        if (glassStyle.textureStrength == GlassStyle().textureStrength) c = c.copy(glassStyle = c.glassStyle.copy(textureStrength = t)) }
    rosacePalette.fineLeadFactor?.let { f ->
        if (fineLeadFactor == null) c = c.copy(fineLeadFactor = f) }
    return c
}

fun renderVitrail(
    targetDrawer: Drawer,
    recette: VitrailConfig,
    canvasWidth: Double,
    canvasHeight: Double,
    requestedPixelScale: Double,
    /** true à l'export (fond transparent) : voir rosaceClearGlass. */
    transparentBackground: Boolean = false
) {
    val config = recette.avecReglagesDePalette()

    // Fond « champ de rayons » : l'échelle suit la largeur du FORMAT (voir
    // RayFieldCompositionSystem.pixelScale, RayField.kt).
    // Format d'impression : l'échelle suit la largeur du cadre (voir
    // PrintFormat.pixelScale, PrintFormat.kt).
    val pixelScale = (config.compositionSystem as? RayFieldCompositionSystem)?.pixelScale(canvasWidth, canvasHeight)
        ?: config.framedPrintFormat()?.pixelScale(canvasWidth, canvasHeight)
        ?: requestedPixelScale

    val scaledCurvatureAmount = config.curvatureAmount * pixelScale

    // Génération (tirages aléatoires) : calculée une fois par recette et
    // par taille, puis réutilisée à chaque image de l'aperçu (voir
    // generateVitrail).
    val (guide, cells, cellColors, materialVariation) =
        generateVitrail(config, canvasWidth, canvasHeight)

    // Système 4 — Plomb (épaisseur et décalage du reflet mis à l'échelle)
    val leadStyle = config.leadStyle.copy(
        width = config.leadStyle.width * pixelScale,
        highlightOffset = config.leadStyle.highlightOffset * pixelScale
    )

    // Système 5 — Verre
    // (Rosace C2 noire : couleurs et textures propres à la variante, voir
    // C2Noir.kt.)
    val c2Variant = if (guide is RosaceGuide) config.c2Noir else null
    val c2Data = if (guide is RosaceGuide && c2Variant != null) c2NoirPieceData(guide.unitPieces, c2Variant) else null
    var glassStyleUsed = config.glassStyle
    if (config.darkGlassTransmission != null) glassStyleUsed = glassStyleUsed.copy(darkGlassTransmission = true)
    if (config.glassOptics != null) glassStyleUsed = glassStyleUsed.copy(optics = config.glassOptics)
    // Biseau métallique des branches d'étoile (B2), porté par la palette.
    val starBevel = if (guide is RosaceGuide) config.rosacePalette.starBevel else null
    if (starBevel != null) glassStyleUsed = glassStyleUsed.copy(starBevel = starBevel)
    val glassShadeStyle = config.glassSystem.createShadeStyle(glassStyleUsed)

    val edgeCurveCache = mutableMapOf<String, EdgeCurve>()


    // Rosace : la pierre (disque plein) sous le verre. Les ouvertures du
    // remplage sont ensuite recouvertes par les pièces de verre.
    val frameOffset = config.framedPrintFormat()?.frame(canvasWidth, canvasHeight)
        ?.let { Vector2(it[0], it[1]) } ?: Vector2(0.0, 0.0)
    if (guide is RosaceGuide) {
        drawRosaceStone(targetDrawer, guide, frameOffset, rosaceStoneColor(guide, config.rosaceScheme, config.rosacePalette))
    }

    // Remplissage (Palette + Verre)
    val drawGlassPieces: () -> Unit = { cells.forEachIndexed { index, cell ->

        if (cell.size < 3) {
            return@forEachIndexed
        }

        // Rosace : arêtes droites (ses courbes sont faites de nombreux petits
        // segments), contour construit directement, sans le cache d'arêtes.
        val contour = if (guide is RosaceGuide) straightContour(cell)
        else createCurvedContour(cell, edgeCurveCache, scaledCurvatureAmount)

        // Rosace en verre clair : la pièce est « vidée » (la pierre, peinte
        // en disque plein, est effacée à cet endroit). À l'export, REPLACE
        // écrit une transparence totale ; la teinte (celle des plombs, alpha
        // 0) évite un liseré coloré au bord des plombs, qui recouvrent tous
        // les contours des pièces. Dans l'aperçu : la couleur du fond.
        if (config.rosaceClearGlass && guide is RosaceGuide) {
            targetDrawer.isolated {
                shadeStyle = null
                stroke = null
                if (transparentBackground) {
                    drawStyle.blendMode = BlendMode.REPLACE
                    val c = config.leadStyle.color
                    fill = ColorRGBa(c.r, c.g, c.b, 0.0)
                } else {
                    fill = config.backgroundColor
                }
                contour(contour)
            }
            return@forEachIndexed
        }

        val cellCenter = polygonCentroid(cell)
        val bounds = contour.bounds

        // Position normalisée DANS la cellule (déjà existant) :
        // pilote la vignette locale (plus clair au centre de
        // la pièce, plus sombre vers ses bords).
        val normalizedCellCenter = Vector2(
            (cellCenter.x - bounds.corner.x) / bounds.width,
            (cellCenter.y - bounds.corner.y) / bounds.height
        )

        // Position normalisée DANS TOUT LE CANEVAS (nouveau) :
        // pilote le dégradé de lumière globale cohérent sur
        // l'ensemble du tableau (voir Glass.kt, section 4).
        val canvasPosition = Vector2(
            cellCenter.x / canvasWidth,
            cellCenter.y / canvasHeight
        )

        // Phase 22 : réglage du rôle de la pièce (couleur, texture, épaisseur).
        val tweak = if (guide is RosaceGuide && config.pieceTweaks.isNotEmpty())
            guide.unitPieces.getOrNull(index)?.role?.let { config.pieceTweaks[it] }
                ?.takeIf { t -> t.maxLightness == null || OkLab.toLab(cellColors[index])[0] <= t.maxLightness }
        else null
        // Couleur imposée par un réglage de rôle : elle reçoit aussi la
        // lumière directionnelle si rosaceLight est donnée (sinon inchangée).
        val pieceColor = tweak?.color?.let { hex ->
            val col = ColorRGBa.fromHex(hex)
            val light = config.rosaceLight
            val unit = if (guide is RosaceGuide) guide.unitPieces.getOrNull(index) else null
            if (light != null && unit != null) rosaceDirectionalLight(col, unit.polygon, light) else col
        } ?: cellColors[index]

        targetDrawer.fill = pieceColor
        targetDrawer.stroke = null

        glassShadeStyle.parameter("cellCenter", normalizedCellCenter)
        glassShadeStyle.parameter("canvasPosition", canvasPosition)
        glassShadeStyle.parameter("opalescence", materialVariation[index])
        // Verre noir traversé par la lumière : transmission de la pièce,
        // selon la clarté de son verre (darkGlassFactor).
        config.darkGlassTransmission?.let { tMax ->
            val v = config.transmissionVariation?.let { 1.0 + it * pieceHash(index) } ?: 1.0
            glassShadeStyle.parameter("transmission", maxOf(1.0, darkGlassFactor(pieceColor, tMax) * v))
        }
        // Texture adoucie pour certaines pièces de rosace (disque « hostie »
        // de C2) ; 1.0 partout ailleurs : rendu inchangé.
        glassShadeStyle.parameter("textureScale", tweak?.textureScale ?:
        if (c2Data != null) c2Data.textureScales[index]
        else if (guide is RosaceGuide) guide.unitPieces.getOrNull(index)?.let { rosaceTextureScale(it.role) } ?: 1.0 else 1.0)
        // Modèle optique (phase 18) : position continue sur le canevas et
        // variation d'épaisseur propre à la pièce.
        config.glassOptics?.let { o ->
            glassShadeStyle.parameter("canvasOrigin", Vector2(bounds.corner.x / canvasWidth, bounds.corner.y / canvasHeight))
            glassShadeStyle.parameter("canvasSize", Vector2(bounds.width / canvasWidth, bounds.height / canvasHeight))
            val role = (guide as? RosaceGuide)?.unitPieces?.getOrNull(index)?.role ?: ""
            val center = if (guide is RosaceGuide) Vector2(guide.center.x + frameOffset.x, guide.center.y + frameOffset.y)
            else Vector2(canvasWidth / 2.0, canvasHeight / 2.0)
            val radial = polygonCentroid(cells[index]) - center
            val (dir0, amp) = glassThickness(role, radial, index)
            val dir = if (tweak?.thicknessInward == true && radial.length > 1e-6) radial.normalized * -1.0 else dir0
            glassShadeStyle.parameter("thickDir", dir)
            glassShadeStyle.parameter("thickAmp", if (o.thickness) (amp * o.thicknessScale * (tweak?.thicknessScale ?: 1.0)).coerceAtMost(0.6) else 0.0)
            if (o.clearGlassDarkenOnly) glassShadeStyle.parameter("thickLift", thicknessLift(pieceColor))
        }
        // Biseau des branches d'étoile (B2) : axe et profil de la branche, en
        // pixels, calculés sur la pièce dessinée (axe radial, branche symétrique).
        if (starBevel != null && guide is RosaceGuide) {
            val role = guide.unitPieces.getOrNull(index)?.role ?: ""
            if (role.endsWith("@branchAxis") || role.endsWith("@branchAxisShade")) {
                val center = Vector2(guide.center.x + frameOffset.x, guide.center.y + frameOffset.y)
                val d = (polygonCentroid(cell) - center).normalized
                val n = Vector2(-d.y, d.x)
                val ss = cell.map { (it - center).dot(d) }
                val tt = cell.map { (it - center).dot(n) }
                val sMin = ss.min(); val sMax = ss.max()
                val iw = tt.indices.maxByOrNull { kotlin.math.abs(tt[it]) } ?: 0
                val w0 = kotlin.math.abs(tt[iw])
                val l = Vector2(glassStyleUsed.lightDirection.x, glassStyleUsed.lightDirection.y).normalized
                glassShadeStyle.parameter("bevelOn", 1.0)
                glassShadeStyle.parameter("bevelA", center + d * sMin)
                glassShadeStyle.parameter("bevelD", d)
                glassShadeStyle.parameter("bevelShape", Vector2(sMax - sMin, maxOf(w0, 1e-3)))
                glassShadeStyle.parameter("bevelShape2", Vector2(ss[iw] - sMin, n.dot(l)))
                glassShadeStyle.parameter("bevelOrigin", Vector2(bounds.corner.x, bounds.corner.y))
                glassShadeStyle.parameter("bevelSize", Vector2(bounds.width, bounds.height))
            } else {
                glassShadeStyle.parameter("bevelOn", 0.0)
            }
        }
        targetDrawer.shadeStyle = glassShadeStyle

        targetDrawer.contour(contour)
    } }

    // Diffusion de la lumière dans le verre (phase 19, GlassDiffusion.kt) :
    // le verre est dessiné dans une image à part, diffusé pièce par pièce,
    // puis posé sur la pierre. Sans diffusion : dessin direct, comme avant.
    val diffusion = config.glassDiffusion?.takeIf { !config.rosaceClearGlass }
    if (diffusion == null) {
        drawGlassPieces()
    } else {
        val layers = GlassDiffusionLayers(Math.round(canvasWidth).toInt(), Math.round(canvasHeight).toInt())
        var leftFill: ColorRGBa? = null
        var leftStroke: ColorRGBa? = null
        targetDrawer.isolatedWithTarget(layers.glass) {
            ortho(layers.glass)
            clear(ColorRGBa.TRANSPARENT)
            drawGlassPieces()
            leftFill = fill
            leftStroke = stroke
        }
        targetDrawer.isolatedWithTarget(layers.ids) {
            ortho(layers.ids)
            clear(ColorRGBa.TRANSPARENT)
            shadeStyle = null
            stroke = null
            cells.forEachIndexed { index, cell ->
                if (cell.size >= 3) {
                    fill = glassPieceIdColor(index)
                    contour(if (guide is RosaceGuide) straightContour(cell)
                    else createCurvedContour(cell, edgeCurveCache, scaledCurvatureAmount))
                }
            }
        }
        layers.diffuseAndDraw(targetDrawer, diffusion, diffusion.radius * canvasWidth)
        // Même état du dessin qu'après le dessin direct (les plombs fins sont
        // tracés ensuite avec cet état).
        targetDrawer.fill = leftFill
        targetDrawer.stroke = leftStroke
        targetDrawer.shadeStyle = glassShadeStyle
    }


    // Bordures (Plomb)
    // (Rosaces B et C : les plombs entre les pièces sont les plus fins de la
    // hiérarchie, RosaceGuide.cellLeadFactor ; les plus épais suivent.)
    // Leur couleur peut aussi différer (RosacePalette.leadFine : « contour
    // décoratif » plus clair que les plombs de structure).
    val baseFine = if (guide is RosaceGuide) maxOf(guide.cellLeadFactor, config.minFineLeadFactor ?: 0.0) else 1.0
    val fineLeadFactor = config.fineLeadFactor ?: baseFine
    val cellLeadStyle = if (guide is RosaceGuide && fineLeadFactor != 1.0)
        leadStyle.copy(
            width = leadStyle.width * fineLeadFactor,
            color = if (c2Variant != null) leadStyle.color else config.rosacePalette.leadFine ?: leadStyle.color
        ) else leadStyle
    config.leadSystem.draw(targetDrawer, cells, edgeCurveCache, scaledCurvatureAmount, cellLeadStyle)

    // Rosace : plombs épais (dessins B et C), puis contour extérieur.
    if (guide is RosaceGuide) {
        drawRosaceLeadLines(targetDrawer, guide, frameOffset, leadStyle.color, leadStyle.width, config.minFineLeadFactor ?: 0.0,
            trimEnds = config.trimLeadEnds)
        drawRosaceRim(targetDrawer, guide, frameOffset, leadStyle.color, leadStyle.width)
        // Phase 22 : soudures aux croisements des plombs (RosaceDetails.kt).
        config.leadJoints?.let { j ->
            drawRosaceLeadJoints(targetDrawer, guide, cells, frameOffset, leadStyle.color,
                leadStyle.width, leadStyle.width * fineLeadFactor, j)
        }
    }
}

/** Tout ce que les tirages aléatoires décident pour une œuvre. */
data class GeneratedVitrail(
    val guide: CompositionGuide,
    val cells: List<List<Vector2>>,
    val cellColors: List<ColorRGBa>,
    val materialVariation: List<Double>
)

// Dernières générations calculées (aperçu, aperçu 2 × 2, export) : la
// génération peut prendre plusieurs dixièmes de seconde, trop pour être refaite à chaque image de l'aperçu. La
// clé est la recette ET la taille : changer l'une ou l'autre relance la
// génération. Aucun effet sur l'image produite.
private val generationCache = object : LinkedHashMap<Triple<VitrailConfig, Double, Double>, GeneratedVitrail>() {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<VitrailConfig, Double, Double>, GeneratedVitrail>?) = size > 4
}

/**
 * Génération d'une œuvre : composition, segmentation, palette,
 * post-traitements de couleur et variation de matière du verre.
 *
 * Random(seed) est recréé à CHAQUE génération, jamais partagé : l'aperçu
 * et l'export haute résolution consomment ainsi chacun leur propre
 * séquence de tirages à partir du même seed, et produisent exactement
 * le même motif (juste à une résolution différente).
 *
 * ⚠ Reproductibilité : l'ordre des appels ci-dessous détermine l'ordre
 * des tirages de random. Le modifier changerait l'œuvre produite par un
 * même seed.
 */
fun generateVitrail(
    config: VitrailConfig,
    canvasWidth: Double,
    canvasHeight: Double
): GeneratedVitrail = generationCache.getOrPut(Triple(config, canvasWidth, canvasHeight)) {
    computeVitrail(config, canvasWidth, canvasHeight)
}

private fun computeVitrail(
    config: VitrailConfig,
    canvasWidth: Double,
    canvasHeight: Double
): GeneratedVitrail {

    val random = Random(config.seed)

    // Format d'impression : la composition est générée dans un cadre aux
    // proportions du format (mêmes tirages), puis placée au centre du
    // canevas (voir PrintFormat.kt).
    val printFrame = config.framedPrintFormat()?.frame(canvasWidth, canvasHeight)
    val contentWidth = printFrame?.get(2) ?: canvasWidth
    val contentHeight = printFrame?.get(3) ?: canvasHeight

    // Système 1 — Composition
    val guide = config.compositionSystem.generate(
        contentWidth,
        contentHeight,
        config.numberOfSites,
        random
    )

    // Système 2 — Segmentation
    val cells = config.segmentationSystem.segment(
        guide,
        contentWidth,
        contentHeight,
        random
    )

    // Système 3 — Palette
    // (Un GuidedPaletteSystem reçoit aussi la composition : répartition
    // radiale de la palette « blanc lumineux », voir Palette.kt. Mêmes
    // tirages que les autres systèmes : une famille et une nuance par
    // cellule.)
    val paletteSystem = config.paletteSystem
    val cellColors = (
            if (paletteSystem is GuidedPaletteSystem) paletteSystem.assignColors(guide, cells, random)
            else paletteSystem.assignColors(cells, random)
            ).toMutableList()

    // Post-traitements SPÉCIFIQUES aux compositions emblématiques (voir
    // Palette.kt) :
    // - croix rayonnante : bras forcés en blanc cassé, médaillon selon
    //   MedallionMode (applyRadiantCrossColors) ;
    // - croix dessinées, tréflée ou celtique : mêmes couleurs de bras et
    //   de médaillon (applyShapedCrossColors, ShapedCross.kt) ;
    // - ange rayonnant : poitrine sombre (teinte de la saison), tête et
    //   ailes en blanc cassé, nimbe doré, cou et robe en ivoire doré
    //   (applyRadiantAngelColors) ;
    // - fond « champ de rayons » : teintes alternées d'un rayon à l'autre
    //   (applyRayFieldColors, RayField.kt) ;
    // - rosace : couleur selon le type et la position de chaque pièce
    //   (applyRosaceColors, Rosace.kt ; aucun tirage).
    // ⚠ Consomment des tirages de random : garder cet appel à cet endroit.
    when (guide) {
        is CompositionGuide.RadiantCross -> applyRadiantCrossColors(
            guide = guide,
            cells = cells,
            cellColors = cellColors,
            armShades = config.crossArmShades,
            medallionShades = config.crossMedallionShades,
            random = random
        )
        is ShapedCrossGuide -> applyShapedCrossColors(
            guide = guide,
            cellColors = cellColors,
            armShades = config.crossArmShades,
            medallionShades = config.crossMedallionShades,
            random = random
        )
        is CompositionGuide.RadiantAngel -> applyRadiantAngelColors(
            guide = guide,
            cells = cells,
            cellColors = cellColors,
            chestShades = config.angelChestShades,
            headShades = config.angelHeadShades,
            haloShades = config.angelHaloShades,
            bodyShades = config.angelRobeShades,
            wingShades = config.angelWingShades,
            random = random
        )
        is RayFieldGuide -> applyRayFieldColors(
            guide = guide,
            cellColors = cellColors,
            random = random
        )
        // Rosace : aucun tirage (couleurs fixées par le type et la
        // position de chaque pièce, pour une symétrie stricte).
        is RosaceGuide -> {
            val light = config.rosaceLight
            if (config.c2Noir != null) applyC2NoirColors(guide, cellColors, config.c2Noir)
            else applyRosaceColors(
                guide = guide,
                cellColors = cellColors,
                scheme = config.rosaceScheme,
                palette = light?.let { config.rosacePalette.copy(lightAmount = it) } ?: config.rosacePalette
            )
            // C2 noire et rosace rayonnante : pas de RosacePalette, la
            // lumière directionnelle s'ajoute à leurs couleurs.
            val noPalette = config.c2Noir != null || (guide.geometry != null && !guide.geometry.sober)
            if (light != null && noPalette) applyRosaceLight(guide, cellColors, light)
        }
        else -> {}
    }

    // Système 5 — Verre (variation de matière de chaque pièce)
    val materialVariation = config.glassSystem.assignMaterialVariation(cells.size, random)

    // Format d'impression : pièces décalées dans le cadre centré (après tous
    // les tirages et post-traitements, qui travaillent dans le cadre).
    if (printFrame != null && (printFrame[0] != 0.0 || printFrame[1] != 0.0)) {
        val dx = printFrame[0]
        val dy = printFrame[1]
        val placed = cells.map { cell -> cell.map { Vector2(it.x + dx, it.y + dy) } }
        return GeneratedVitrail(guide, placed, cellColors, materialVariation)
    }

    return GeneratedVitrail(guide, cells, cellColors, materialVariation)
}

/** Facteur de transmission d'une pièce (VitrailConfig.darkGlassTransmission) :
 *  tMax pour un verre de clarté OKLab ≤ 0,20, 1,0 pour un verre de clarté
 *  ≥ 0,55, linéaire entre les deux. */
fun darkGlassFactor(color: ColorRGBa, tMax: Double): Double {
    val l = OkLab.toLab(color)[0]
    val k = ((0.55 - l) / (0.55 - 0.20)).coerceIn(0.0, 1.0)
    return 1.0 + (tMax - 1.0) * k
}


/** Phase 18 ter : part de l'éclaircissement du côté mince conservée selon la
 *  clarté OKLab du verre : 1,0 (inchangé) jusqu'à 0,60, 0,0 (l'épaisseur ne
 *  fait qu'assombrir) à partir de 0,85, linéaire entre les deux. */
fun thicknessLift(color: ColorRGBa): Double {
    val l = OkLab.toLab(color)[0]
    return ((0.85 - l) / (0.85 - 0.60)).coerceIn(0.0, 1.0)
}


/** Valeur déterministe dans [-1, 1] pour la pièce d'indice i (aucun tirage
 *  aléatoire : l'ordre des tirages de renderVitrail() reste inchangé). */
fun pieceHash(i: Int): Double {
    var h = (i.toLong() * 2654435761L + 0x9E3779B9L) and 0xFFFFFFFFL
    h = (h xor (h ushr 15)) * 0x2C1B3C6DL and 0xFFFFFFFFL
    h = h xor (h ushr 12)
    return (h % 2001L) / 1000.0 - 1.0
}


/** Variation d'épaisseur d'une pièce (modèle optique, phase 18) : direction
 *  (coordonnées de la pièce, y vers le bas) et amplitude (part de lumière
 *  retirée du côté le plus épais, ajoutée du côté le plus mince), selon le
 *  rôle de la pièce, déterministe (pieceHash, aucun tirage aléatoire).
 *   - fond, bordure : direction libre, amplitude 0,10 à 0,20 ;
 *   - pétales, flammes, calice, pointes : le long de l'axe du pétale (±25°),
 *     0,07 à 0,14 ;
 *   - croix : le long du bras (±15°), 0,05 à 0,10 ;
 *   - hostie, couronne : 0,03. */
fun glassThickness(role: String, radial: Vector2, index: Int): Pair<Vector2, Double> {
    val h1 = pieceHash(index); val h2 = pieceHash(index + 7919); val h3 = pieceHash(index + 104729)
    val axis = if (radial.length > 1e-6) Math.atan2(radial.y, radial.x) else 0.0
    val base = role.substringBefore('@')
    val (angle, amp) = when {
        role == "out0" || role == "out1@fieldOuter" || role == "deepBig" -> Pair(Math.PI * h1, 0.15 + 0.05 * h2)
        base == "mid1" || base == "mid0" || role == "cen1@calyx" || role == "gold@petalTip" ->
            Pair(axis + Math.toRadians(25.0) * h1, 0.105 + 0.035 * h2)
        role == "cross" -> Pair(axis + Math.toRadians(15.0) * h1, 0.075 + 0.025 * h2)
        else -> Pair(Math.PI * h1, 0.03)
    }
    val sign = if (h3 < 0) -1.0 else 1.0
    return Pair(Vector2(Math.cos(angle) * sign, Math.sin(angle) * sign), amp)
}
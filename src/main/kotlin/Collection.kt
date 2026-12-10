import org.openrndr.draw.Drawer
import java.io.File

/*
 * LA COLLECTION DE ROSACES — export (touche « d » de TemplateProgram).
 *
 * Les 28 rosaces validées : dessins A (médiéval), B1 (amandes), B2 (étoile)
 * et C2 (croix fleurie), dans les sept palettes. La liste fait foi :
 * RosacePalettes.COLLECTION (Rosace.kt) pour les 27 rosaces à RosacePalette,
 * plus la C2 noire (C2Noire, C2Noir.kt). Toute nouvelle version validée doit
 * remplacer l'ancienne À CES ENDROITS, pour que l'export reste à jour.
 *
 * Fichiers : exports/collection/<Palette>_<Dessin>.png (par exemple
 * Vert_B1.png, Noir_C2.png), remplacés à chaque export.
 */

/** Recette d'une rosace C2 (croix fleurie, calice doré) pour une palette :
 *  la recette dans laquelle toutes les C2 à RosacePalette ont été validées
 *  (anciennement C2NoirGlassStudy.blueReference). */
fun recetteC2(base: VitrailConfig, palette: RosacePalette): VitrailConfig = base.copy(
    compositionSystem = CrossFlowerRosaceCompositionSystem(),
    segmentationSystem = RosaceSegmentationSystem(),
    curvatureAmount = 0.0,
    leadStyle = base.leadStyle.copy(width = 1.2, color = palette.lead),
    glassStyle = base.glassStyle.copy(opalescenceStrength = 0.05),
    rosacePalette = palette,
    c2Noir = null,
    darkGlassTransmission = null,
    // Extrémités droites des plombs épais qui s'arrêtent sur un plomb plus
    // fin (sinon les bords de la croix débordent dans l'hostie).
    trimLeadEnds = true,
    printFormat = PrintFormat(300.0, 300.0, 300.0))

/** Exporte des rosaces A, B1, B2 (ou d'autres dessins) dans la recette des
 *  rosaces de TemplateProgram (rosaceDesignRecipe), chacune avec son dessin
 *  et sa palette ; plomb de la palette. Fichiers : <folder>/<identifiant>.png.
 *  sizePx : côté de l'image en pixels ; null = taille du format d'impression. */
fun exportRosaceSeries(drawer: Drawer, recipe: VitrailConfig, referenceWidth: Double,
                       items: List<Triple<String, CompositionSystem, RosacePalette>>,
                       folder: String, sizePx: Int? = null): List<File> {
    val dir = File(folder).apply { mkdirs() }
    return items.map { (id, design, p) ->
        val cfg = recipe.copy(compositionSystem = design, rosacePalette = p,
            leadStyle = recipe.leadStyle.copy(color = p.lead),
            trimLeadEnds = design is CrossFlowerRosaceCompositionSystem)
        val px = sizePx ?: cfg.printFormat?.widthPx ?: 3543
        val py = sizePx ?: cfg.printFormat?.heightPx ?: 3543
        exportHighResolution(drawer, cfg, px, py, referenceWidth, outputFile = File(dir, "$id.png"))
    }
}

/** Exporte des rosaces C2 dans la recette des C2 (recetteC2).
 *  Fichiers : <folder>/<identifiant>.png. sizePx : comme exportRosaceSeries. */
fun exportC2Series(drawer: Drawer, base: VitrailConfig, referenceWidth: Double,
                   palettes: List<Pair<String, RosacePalette>>,
                   folder: String, sizePx: Int? = null): List<File> {
    val dir = File(folder).apply { mkdirs() }
    return palettes.map { (id, p) ->
        val cfg = recetteC2(base, p)
        val px = sizePx ?: cfg.printFormat?.widthPx ?: 3543
        val py = sizePx ?: cfg.printFormat?.heightPx ?: 3543
        exportHighResolution(drawer, cfg, px, py, referenceWidth, outputFile = File(dir, "$id.png"))
    }
}

/** Exporte toute la collection (28 rosaces) dans exports/collection/.
 *  rosaceRecipe : recette des rosaces A, B (rosaceDesignRecipe) ;
 *  base : recette de base (config) ; rotations : 12 pour la collection ;
 *  sizePx : côté des images en pixels (8268 = 70 cm à 300 dpi). */
fun exportCollection(drawer: Drawer, rosaceRecipe: VitrailConfig, base: VitrailConfig, rotations: Int,
                     referenceWidth: Double, sizePx: Int) {
    val dessins = mapOf(
        "A" to MedievalRosaceCompositionSystem(rotations = rotations) as CompositionSystem,
        "B1" to OrientalRosaceCompositionSystem(StyledRosace.Style.ORIENTAL_ALMONDS, rotations) as CompositionSystem,
        "B2" to OrientalRosaceCompositionSystem(StyledRosace.Style.ORIENTAL_STAR, rotations) as CompositionSystem)
    val dossier = "exports/collection"
    // A, B1, B2 : recette des rosaces, plomb de chaque palette.
    exportRosaceSeries(drawer, rosaceRecipe, referenceWidth,
        RosacePalettes.COLLECTION.filter { (_, dessin, _) -> dessin != "C2" }
            .map { (nom, dessin, palette) -> Triple(nom, dessins.getValue(dessin), palette) },
        dossier, sizePx)
    // C2 (sauf la noire) : recette des C2.
    exportC2Series(drawer, base, referenceWidth,
        RosacePalettes.COLLECTION.filter { (_, dessin, _) -> dessin == "C2" }
            .map { (nom, _, palette) -> nom to palette },
        dossier, sizePx)
    // C2 noire : sa propre recette (C2Noir.kt).
    exportHighResolution(drawer, C2Noire.recette(base), sizePx, sizePx, referenceWidth,
        outputFile = File(dossier, "Noir_C2.png"))
}
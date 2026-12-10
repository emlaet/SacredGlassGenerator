import org.openrndr.application
import org.openrndr.color.ColorRGBa
import org.openrndr.math.Vector2
import org.openrndr.draw.*
import org.openrndr.extensions.Screenshots

// --------------------------------------------------
// PROGRAMME PRINCIPAL
// --------------------------------------------------
//
// Ce fichier n'implémente plus aucune logique de composition,
// segmentation, palette, plomb ou verre : il se contente
// d'assembler les 5 systèmes (Composition.kt, Segmentation.kt,
// Palette.kt, Leading.kt, Glass.kt) et de piloter la boucle de
// rendu OpenRNDR. Les arêtes courbes partagées sont dans
// EdgeCurves.kt. Les données de palettes (saisons liturgiques)
// sont dans Palette.kt, après les algorithmes. La génération et le
// dessin (renderVitrail) sont dans Renderer.kt : ce fichier construit
// seulement la "recette" (VitrailConfig) et gère la fenêtre et les
// touches. L'export haute résolution est dans Export.kt.
//
// Réglage actuel : rosace C2 noire de la collection (c2NoirRecipe, C2Noir.kt).
// Touches : « e » = export haute résolution de la recette affichée ;
// « d » = export de toute la collection de rosaces (exports/collection/) ;
// barre d'espace = capture de la fenêtre.
// Autres recettes : croix dessinées (ShapedCross.kt) : tréflée, celtique et
// rondouillarde (trefoilRecipe, celticRecipe, roundedRecipe) ; fond « champ
// de rayons » (rayFieldRecipe) ; rosaces ; ornement. Les baies en arc et les
// motifs raccordables (végétal, éclats) ont été retirés le 9 déc. 2026
// (historique Git). Recette de base (config), toujours disponible :
// Composition RadiantAngel + Segmentation
// RadiantAngel + Palette aléatoire pondérée (vert, temps ordinaire)
// + Basic (plomb noir simple) + Procedural (avec lumière globale +
// opalescence), variante « robe liturgique » (sans rayons de lumière,
// robe aux couleurs de la palette — voir angelRobeVariant plus bas).
// L'ange rayonnant est dérivé de la croix rayonnante
// décrite ci-dessous, mais ses rayons partent de la POITRINE (petit
// médaillon sombre) : vers le bas la robe, vers le haut le cou et la
// tête ronde entourée d'un nimbe doré, de part et d'autre deux ailes
// levées découpées en plumes, et quelques rayons de lumière entre les
// ailes et la robe (voir Ange.kt pour tous les réglages de forme).
//
// Croix rayonnante (CroixRayonnante.kt) : Composition RadiantCross +
// Segmentation RadiantCross. Des rayons indépendants depuis
// un centre, mais certains rayons sont désignés comme les bras
// d'une croix latine (plus longs, forcés en blanc cassé) tandis que
// les autres jouent le rôle de rayons de lumière plus courts et
// colorés autour d'elle — esprit "croix de lumière/gloire", sans
// avoir besoin de découpe géométrique (pas de soustraction de
// polygones dans la boîte à outils) : la croix EST simplement un
// groupe de rayons plus longs et distinctement colorés.
//
// Alternatives déjà implémentées et prêtes à l'emploi (voir les
// lignes marquées "// <-- swap ici" plus bas) :
//
//   Composition/Segmentation couplées (échanger les deux ensemble).
//   Les systèmes du début (grille, sites et Voronoï, courbes guides,
//   radial, Sunburst) ont été retirés le 10 déc. 2026 (historique Git) :
//   - RadiantCrossCompositionSystem(...) + RadiantCrossSegmentationSystem()
//     (croix rayonnante — voir radiantCrossComposition plus bas)
//   - RadiantAngelCompositionSystem()  + RadiantAngelSegmentationSystem()
//     (ange entouré de rayons colorés)
//   - angelRobeVariant (voir plus bas) + RadiantAngelSegmentationSystem()
//     (ange sans rayons, robe aux couleurs de la saison)
//
//   Palette (algorithme de répartition) :
//   - RandomPaletteSystem(flatColors)                 [résultat "poivre et sel" sur cellules petites/nombreuses, évité]
//   - AdjacencyAwarePaletteSystem(flatColors)          [pousse à l'alternance, pas au regroupement]
//   - CappedClusterPaletteSystem(paletteFamilies, ...) [pour cellules petites et nombreuses — voir Palette.kt]
//   - WeightedRandomPaletteSystem(paletteFamilies)     [réglage actuel]
//
//   Palette (saison liturgique) : voir la ligne "val liturgicalPalette"
//   plus bas, et Palette.kt pour les sept palettes disponibles.
//
//   Plomb :
//   - LeadStyle(width = strokeWeight, color = strokeColor)                      [réglage actuel]
//   - LeadStyle(..., highlightColor = ColorRGBa.WHITE.opacify(0.55), lightDirection = lightDirection)
//     (⚠ testé puis écarté — jugé moins bon que le trait noir simple)

fun main() = application {

    configure {
        width = 768
        height = 576
    }

    program {

        // ------------------------
        // PARAMÈTRES
        // ------------------------

        val seed = 123
        // Random(seed) est recréé à chaque appel de renderVitrail() (voir
        // Renderer.kt), jamais gardé ici — l'aperçu et l'export produisent
        // ainsi exactement le même motif.

        // Nombre de régions demandé à la composition (paramètre de
        // CompositionSystem.generate) ; ignoré par les compositions
        // actuelles, qui fixent elles-mêmes leur découpe.
        val numberOfSites = 45

        // Nuances blanc cassé des BRAS de la croix — constantes à travers
        // toutes les saisons (voir LiturgicalPalettes.CROSS_ARM_SHADES
        // dans Palette.kt).
        val crossArmShades = LiturgicalPalettes.CROSS_ARM_SHADES

        // Système 1/2 — croix rayonnante (voir RadiantCrossCompositionSystem
        // / RadiantCrossSegmentationSystem, CroixRayonnante.kt). Des rayons
        // indépendants depuis un centre, mais certains rayons sont désignés comme les bras
        // d'une croix latine (plus longs, fenêtres angulaires fixes) et
        // le reste comme des rayons de lumière plus courts autour d'elle.
        val crossNumberOfRays = 30
        val crossCoreRadiusRatio = 0.09
        val crossAngleIrregularity = 0.30
        val crossMinDivisionsPerRay = 2
        val crossMaxDivisionsPerRay = 4
        val crossLightLengthMinRatio = 0.25
        val crossLightLengthMaxRatio = 0.50
        // Fenêtres angulaires des 4 bras (voir la convention d'angle dans
        // CompositionGuide.ArmWindow). Longueurs choisies pour dépasser
        // NETTEMENT le maximum des rayons de lumière (0.50 ci-dessus) —
        // avec les tout premiers réglages (haut=0.35, gauche/droite=0.55),
        // les rayons de lumière (qui allaient jusqu'à 0.65) pouvaient
        // dépasser la croix elle-même à ces endroits, la noyant dans le
        // décor. Le bras du bas nettement plus long que celui du haut
        // donne la proportion d'une croix LATINE (contrairement à une
        // croix grecque à bras égaux).
        val crossArmWindows = listOf(
            CompositionGuide.ArmWindow("haut", 270.0, 17.0, 0.62),
            CompositionGuide.ArmWindow("bas", 90.0, 17.0, 1.00),
            CompositionGuide.ArmWindow("gauche", 180.0, 17.0, 0.78),
            CompositionGuide.ArmWindow("droite", 0.0, 17.0, 0.78)
        )

        val curvatureAmount = 2.0

        // Système 5 — voir la construction de GlassStyle plus bas
        // pour les paramètres de rendu du verre (texture, stries,
        // lumière directionnelle).

        // Direction de lumière PARTAGÉE entre le Plomb (Système 4) et
        // le Verre (Système 5) — c'est ce qui unifie tout le tableau
        // sous UNE SEULE source de lumière plutôt que des pièces
        // éclairées indépendamment. Vecteur non-normalisé : seul son
        // sens compte pour le Plomb, la normalisation se fait dans le
        // shader pour le Verre.
        val lightDirection = Vector2(-0.35, -1.0)

        val strokeWeight = 5.0
        val strokeColor = ColorRGBa.BLACK

        // Bleu nuit profond — fond de la croix rayonnante : l'emblème ne
        // couvre pas tout le canevas (voir RadiantCrossCompositionSystem),
        // le fond doit donc être une vraie couleur de "ciel" plutôt qu'un
        // blanc neutre.
        val backgroundColor = ColorRGBa.fromHex("#0E2A47")

        // Système 3 — saison liturgique (données dans Palette.kt).
        //
        // <-- swap ici : palette active. Sept disponibles :
        //   LiturgicalPalettes.ORDINAIRE — vert, temps ordinaire
        //   LiturgicalPalettes.NOEL      — blanc lumineux, Noël/Pâques (ocres au centre, blancs vers l'extérieur)
        //   LiturgicalPalettes.AVENT     — violet, Avent/Carême
        //   LiturgicalPalettes.ROUGE     — rouge, Pentecôte/martyrs
        //   LiturgicalPalettes.NOIRE     — noir, funérailles (facultatif)
        //   LiturgicalPalettes.ROSE      — rose, Gaudete/Laetare
        //   LiturgicalPalettes.MARIAL    — bleu marial (privilège régional, PAS une des six couleurs universelles) [réglage actuel]
        val liturgicalPalette = LiturgicalPalettes.MARIAL

        // <-- swap ici : teinte du MÉDAILLON, indépendante de la saison
        // (voir MedallionMode dans Palette.kt) :
        //   MedallionMode.HOST     — toujours crème, lecture "hostie" [réglage actuel]
        //   MedallionMode.SEASONAL — cœur sombre propre à la saison active
        // (Croix rayonnante uniquement : l'ange a toujours une poitrine
        // sombre de la saison et une tête claire — voir angelChestShades
        // dans la recette ci-dessous.)
        val medallionMode = MedallionMode.HOST

        val paletteFamilies = liturgicalPalette.families
        val crossMedallionShades = liturgicalPalette.medallionShades(medallionMode)

        // ------------------------
        // RECETTE — assemblage des 5 systèmes
        // ------------------------
        //
        // Tout ce qui définit l'œuvre est réuni dans une seule
        // VitrailConfig (voir Renderer.kt). renderVitrail() se charge
        // ensuite de la génération et du dessin, pour l'aperçu comme
        // pour l'export.
        // Croix rayonnante (réglage actuel de la recette ci-dessous). Pour
        // l'ange : remplacer radiantCrossComposition par angelRobeVariant
        // (ou RadiantAngelCompositionSystem()), et
        // RadiantCrossSegmentationSystem() par RadiantAngelSegmentationSystem()
        // (Ange.kt).
        val radiantCrossComposition = RadiantCrossCompositionSystem(
            coreRadiusRatio = crossCoreRadiusRatio,
            numberOfRays = crossNumberOfRays,
            angleIrregularity = crossAngleIrregularity,
            minDivisionsPerRay = crossMinDivisionsPerRay,
            maxDivisionsPerRay = crossMaxDivisionsPerRay,
            lightLengthMinRatio = crossLightLengthMinRatio,
            lightLengthMaxRatio = crossLightLengthMaxRatio,
            armWindows = crossArmWindows
        )

        // Ange rayonnant, variante « robe liturgique » : pas de rayons de
        // lumière, la robe (plus large et plus finement découpée) porte
        // les couleurs de la palette liturgique active, et les ailes
        // sont un peu plus ouvertes. Pour revenir à l'ange entouré de
        // rayons colorés, remplacer dans la recette ci-dessous
        // angelRobeVariant par RadiantAngelCompositionSystem().
        val angelRobeVariant = RadiantAngelCompositionSystem(
            showLightRays = false,
            robeUsesPalette = true,
            bodyHalfWidthDegrees = 26.0,
            bodyRayCount = 6,
            bodyMinDivisionsPerRay = 3,
            bodyMaxDivisionsPerRay = 4,
            wingCenterDegrees = 196.0,
            wingHalfWidthDegrees = 38.0,
            // Ailes raccourcies par rapport au premier réglage de la
            // variante (1.05 / 0.50 : envergure ~550 px à l'aperçu),
            // pour équilibrer la robe : 0.80 / 0.38 donne ~440 px
            // (−20 %). Autres essais comparés : 0.95 / 0.46 (−8 %,
            // différence à peine visible), 0.72 / 0.34 (−27 %).
            wingLowerLengthRatio = 0.38,
            wingPeakLengthRatio = 0.80
        )

        // <-- swap ici : FORMAT D'IMPRESSION (voir PrintFormat.kt) — taille
        // réelle du produit en millimètres (fond perdu compris si le gabarit
        // en demande un) et résolution en dpi (ppp, 300 au minimum pour
        // Gelato). L'export (touche « e ») fait alors largeur ÷ 25,4 × dpi
        // pixels de large, et la composition est cadrée aux proportions du
        // format (un carré pour 60 × 60 cm), dans l'aperçu comme à l'export.
        //   null                                — export par défaut : 3600 × 2700 px (4:3)
        //   PrintFormat(600.0, 600.0, 300.0)    — aluminium 60 × 60 cm, 300 ppp (7087 × 7087 px)
        //   PrintFormat(400.0, 600.0, 300.0)    — 40 × 60 cm (2:3), 300 ppp (4724 × 7087 px)
        //   PrintFormat(300.0, 225.0, 300.0)    — 30 × 22,5 cm (4:3), 300 ppp : l'export actuel
        // Ne s'applique pas au champ de rayons (qui
        // a son propre format, plus bas).
        val printFormat: PrintFormat? = PrintFormat(600.0, 600.0, 300.0)

        val config = VitrailConfig(
            seed = seed,
            numberOfSites = numberOfSites,

            // Système 1 — Composition
            // Alternatives disponibles : radiantCrossComposition (croix rayonnante), RadiantAngelCompositionSystem()
            // (ange entouré de rayons colorés) — voir juste au-dessus de la recette
            compositionSystem = radiantCrossComposition, // <-- swap ici

            // Système 2 — Segmentation (à échanger avec la composition)
            // Alternatives disponibles : RadiantCrossSegmentationSystem(),
            // RadiantAngelSegmentationSystem()
            segmentationSystem = RadiantCrossSegmentationSystem(), // <-- swap ici

            // Système 3 — Palette
            // Les rayons de lumière n'ont pas besoin de regroupement
            // (CappedClusterPaletteSystem) — ce sont déjà de grandes formes
            // distinctes, un tirage indépendant pondéré suffit. Voir
            // Palette.kt pour le détail des essais précédents pertinents
            // pour les styles à cellules petites et nombreuses (Voronoï).
            // raysPaletteSystem (Palette.kt) : WeightedRandomPaletteSystem(paletteFamilies)
            // pour toutes les palettes, sauf la palette « blanc lumineux » de
            // Noël/Pâques, répartie en rayons (RadialLuminousPaletteSystem :
            // ocres près du centre, blancs chauds et froids vers l'extérieur).
            paletteSystem = liturgicalPalette.raysPaletteSystem(), // <-- swap ici
            crossArmShades = crossArmShades,
            crossMedallionShades = crossMedallionShades,

            // Système 4 — Plomb
            // Trait noir simple, sans reflet — préférence confirmée
            // après test du reflet décalé (jugé moins bon que le simple
            // trait noir).
            // Extrémités RONDES (LineCap.ROUND) : les cercles et les arcs
            // (nimbe et tête de l'ange, médaillon de la croix) sont faits de nombreuses petites arêtes, tracées une à
            // une ; avec des extrémités droites (BUTT), leurs jonctions
            // laissaient des encoches claires et le plomb paraissait
            // pointillé. Une extrémité ronde recouvre chaque jonction,
            // comme une soudure d'étain (voir LeadStyle.lineCap, Leading.kt).
            leadSystem = BasicLeadSystem(),
            leadStyle = LeadStyle(
                width = strokeWeight,
                color = strokeColor,
                lineCap = LineCap.ROUND
            ),

            // Système 5 — Verre
            // Cinquième réglage (voir l'en-tête de Glass.kt pour
            // l'historique complet) — celui-ci corrige un défaut différent
            // des précédents : le médaillon central (une forme compacte,
            // quasi circulaire) apparaissait plat/blanc uni alors que les
            // quartiers de rayon (allongés) montraient une bonne texture
            // avec les mêmes réglages. La vignette de lumière sature plus
            // vite sur une forme compacte que sur une forme allongée (pas
            // de "coins" pour tirer la distance au centre vers le haut).
            // Mesuré sur le rendu réel : 92% des pixels du médaillon
            // au-delà de 250/255, écart-type de 1.8 seulement. Corrigé en
            // resserrant la vignette (elle affecte alors toute forme, pas
            // seulement les formes allongées) : 62% de saturation avec
            // une vraie texture visible, sans dégrader le rendu des
            // quartiers de rayon.
            glassSystem = ProceduralGlassSystem(), // <-- swap ici
            glassStyle = GlassStyle(
                textureStrength = 0.26,
                streakStrength = 0.28,
                streakAngle = 0.6,
                localLightStrength = 0.22,
                lightDirection = lightDirection,
                globalLightStrength = 0.18,
                opalescenceStrength = 0.10
            ),

            curvatureAmount = curvatureAmount,
            backgroundColor = backgroundColor,

            // Ange rayonnant : poitrine dans la teinte sombre de la saison
            // active. Tête, nimbe, robe et ailes gardent leurs teintes par
            // défaut (voir ANGEL_…_SHADES dans Palette.kt).
            angelChestShades = liturgicalPalette.seasonalMedallionShades,

            // Format d'impression (voir printFormat plus haut)
            printFormat = printFormat
        )

        // Croix DESSINÉES (ShapedCross.kt), fond transparent à l'export,
        // médaillon selon medallionMode plus haut :
        // - croix tréflée grecque (quatre bras égaux, comme la croix de
        //   saint Maurice) ; croix latine : equalArms = false ;
        // - croix celtique (latine) ;
        // - croix « rondouillarde » : sans rayons, les couleurs de la saison
        //   dans les pièces de la croix (voir roundedScheme ci-dessous).
        val trefoilRecipe = config.copy(
            compositionSystem = ShapedCrossCompositionSystem(ShapedCrossStyle.TREFOIL),
            segmentationSystem = ShapedCrossSegmentationSystem()
        )
        val celticRecipe = config.copy(
            compositionSystem = ShapedCrossCompositionSystem(ShapedCrossStyle.CELTIC),
            segmentationSystem = ShapedCrossSegmentationSystem()
        )
        // <-- swap ici : dessin intérieur de la croix rondouillarde (RoundedPatterns.kt) :
        //   RoundedPattern.GEMS    — croix gemmée : corps ivoire, filet coloré, cinq pierres serties [réglage actuel]
        //   RoundedPattern.LANCETS — lancettes rayonnantes, en dégradé (comme une rose)
        //   RoundedPattern.RHOMBI  — losanges en spirale, en dégradé
        //   RoundedPattern.PLAIN   — découpe simple, couleurs selon roundedScheme ci-dessous
        // Les motifs ont leur propre cœur doré (medallionMode ne s'y applique pas).
        val roundedPattern = RoundedPattern.GEMS
        // <-- swap ici : couleurs de la découpe simple (RoundedPattern.PLAIN, ShapedCross.kt) :
        //   RoundedCrossScheme.PINWHEEL       — cœur clair, bouts des bras en deux tons alternés [réglage actuel]
        //   RoundedCrossScheme.CORE           — cœur dans la couleur de la saison, bouts plus clairs
        //   RoundedCrossScheme.TIPS           — cœur blanc cassé, bouts dans la couleur de la saison
        //   RoundedCrossScheme.PINWHEEL_LIGHT — cœur de la saison, bouts alternés clair / blanc cassé
        // Pour la croix blanche entourée de rayons : retirer tierShades et
        // showRays = false.
        val roundedScheme = RoundedCrossScheme.PINWHEEL
        val roundedRecipe = config.copy(
            compositionSystem = ShapedCrossCompositionSystem(
                ShapedCrossStyle.ROUNDED,
                showRays = false,
                tierShades = liturgicalPalette.roundedCrossShades(roundedScheme),
                pattern = roundedPattern,
                patternColors = liturgicalPalette.roundedCrossColors()
            ),
            segmentationSystem = ShapedCrossSegmentationSystem()
        )
        // FOND « CHAMP DE RAYONS » (RayField.kt) — un fond seul, dans l'esprit
        // d'un vitrail, à superposer sous un autre calque (carte de vœux
        // Gelato…) : rayons en deux teintes alternées, anneaux de plomb
        // concentriques continus, sur tout le format, fond perdu compris.
        // FORMAT en millimètres (format fini + fond perdu de chaque côté),
        // RÉSOLUTION en dpi (ppp) : l'export (touche « e ») fait
        // (format fini + 2 × fond perdu) ÷ 25,4 × dpi pixels de côté. Le
        // format doit être celui du produit Gelato, sinon Gelato agrandit
        // l'image et la résolution réelle baisse (un fichier prévu pour
        // 141 mm, imprimé sur environ 206 mm, n'est plus qu'à ~214 ppp).
        // Changer dpi ne change pas le dessin, seulement le nombre de pixels.
        // ⚠ dpi est une RÉSOLUTION (300 à 600), pas une taille : une valeur
        // très élevée demanderait une image de centaines de milliers
        // de pixels de côté, impossible à créer. Ce réglage ne vaut que pour
        // le champ de rayons ; pour les autres recettes, voir printFormat.
        // Dans l'aperçu, le format est centré. Plombs droits (courbure 0) ;
        // largeur du plomb : leadWidthMm à l'impression (0,762 mm).
        // COULEURS DU FOND : elles suivent la palette active (liturgicalPalette,
        // plus haut), d'après la liste RayFieldBackgrounds (RayField.kt) :
        //   Blanc (Noël/Pâques) — bleu nuit de l'ange     #16214A / #1C2A5C
        //   Rouge               — bleu canard profond     #072A30 / #0A343B
        //   Vert (ordinaire)    — bleu nuit franc         #16214A / #1C2A5C
        //   Violet              — pierre chaude claire   #D2CBC0 / #DED8CE
        //   Rose                — vert sapin franc        #0D2A22 / #11332A
        //   Bleu marial         — blanc froid très pâle   #F3F4F2 / #E4E7EA
        //   Noir                — blanc cassé / gris clair #F0EFEC / #DCDAD5
        // <-- swap ici : pour un autre fond que celui de la saison, par exemple :
        //   val rayFieldBackground = RayFieldBackgrounds.ROUGE
        val rayFieldBackground = RayFieldBackgrounds.NOEL

        // <-- swap ici : réglages du fond. Exemples :
        //   trimWidthMm = 200.0, trimHeightMm = 200.0 — carte carrée de 20 cm
        //   trimWidthMm = 148.0, trimHeightMm = 210.0 — format A5 portrait
        //   dpi = 600.0                            — export deux fois plus fin
        //   rayCount = 32                          — 32 rayons au lieu de 24
        //   medallionRadius = 0.06                 — médaillon plein au centre
        //   shades = liturgicalPalette.rayFieldShades(),
        //   medallionShades = liturgicalPalette.rayFieldMedallionShades()
        //                                          — rayons dans la couleur principale de la saison, au lieu du fond de la liste
        val rayField = RayFieldCompositionSystem(
            trimWidthMm = 141.0,
            trimHeightMm = 141.0,
            bleedMm = 3.0,
            dpi = 600.0,
            rayCount = 24,
            shades = rayFieldBackground.shades,
            medallionShades = rayFieldBackground.medallionShades
        )
        val rayFieldRecipe = config.copy(
            compositionSystem = rayField,
            segmentationSystem = RayFieldSegmentationSystem(),
            curvatureAmount = 0.0,
            leadStyle = config.leadStyle.copy(width = rayField.referenceLeadWidth()),
        )

        // ------------------------
        // ROSACE (Rosace.kt)
        // ------------------------
        // Rosace rayonnante gothique : remplage en pierre, vitraux au plomb,
        // symétrie stricte. Aucun tirage aléatoire (le seed ne change que la
        // matière du verre).
        // <-- swap ici : nombre de rotations (secteurs identiques), de 3 à 48.
        // Pair : les trèfles alternent de couleur d'un secteur à l'autre.
        // Exemples essayés : 4, 5, 6, 8, 10, 12, 16, 24.
        val rosaceRotations = 12
        // <-- swap ici : couleurs de la rosace (RosaceSchemes, Rosace.kt) :
        //   RosaceSchemes.forLiturgical(liturgicalPalette) — suit la palette de la saison choisie plus haut
        //   RosaceSchemes.CATHEDRALE       — bleu et rouge, trèfles jaunes et blancs
        //   RosaceSchemes.ORDINAIRE        — vert (Temps ordinaire)
        //   RosaceSchemes.NOEL             — blanc lumineux (Noël, Pâques)
        //   RosaceSchemes.AVENT            — violet (Avent, Carême)
        //   RosaceSchemes.ROUGE            — rouge (Passion, Pentecôte, martyrs)
        //   RosaceSchemes.NOIRE            — noir (défunts)
        //   RosaceSchemes.ROSE             — rose (Gaudete, Laetare)
        //   RosaceSchemes.MARIAL           — bleu marial (dévotionnel)
        //   RosaceSchemes.PIERRE_ET_PLOMB  — pierre et plombs seuls, verre blanc cassé
        val rosaceScheme = RosaceSchemes.PIERRE_ET_PLOMB
        // <-- swap ici : format de la rosace (carré). 300 × 300 mm à 300 ppp
        // = export de 3543 × 3543 px ; PrintFormat(600.0, 600.0, 300.0) pour
        // un tirage de 60 × 60 cm (7087 × 7087 px). Hors du disque, l'export
        // est transparent.
        val rosaceRecipe = config.copy(
            compositionSystem = RosaceCompositionSystem(rotations = rosaceRotations),
            segmentationSystem = RosaceSegmentationSystem(),
            curvatureAmount = 0.0,
            // Plomb fin : la rosace compte plus de 2 000 pièces.
            leadStyle = config.leadStyle.copy(width = 1.2),
            // Opalescence réduite : les pièces homologues gardent le même éclat.
            glassStyle = config.glassStyle.copy(opalescenceStrength = 0.05),
            rosaceScheme = rosaceScheme,
            printFormat = PrintFormat(300.0, 300.0, 300.0)
        )

        // ------------------------
        // ROSACES A, B, C (Rosace.kt, RosaceStyles.kt)
        // ------------------------
        // Dessins validés le 2 nov. 2026 ; une palette PAR RÔLES commune
        // (RosacePalettes). Aucun tirage aléatoire. Réglés pour 12 rotations
        // (rosaceRotations, plus haut).
        // <-- swap ici : dessin de la rosace (les quatre dessins de la collection ;
        // les dessins non retenus ont été retirés le 10 déc. 2026) :
        //   MedievalRosaceCompositionSystem(rotations = rosaceRotations)       — A, médiévale (pierre)
        //   OrientalRosaceCompositionSystem(StyledRosace.Style.ORIENTAL_ALMONDS, rosaceRotations)
        //                                                                      — B1, amandes, croix de mandorles (pierre)
        //   OrientalRosaceCompositionSystem(StyledRosace.Style.ORIENTAL_STAR, rosaceRotations)
        //                                                                      — B2, étoile, médaillon étoilé (pierre)
        //   CrossFlowerRosaceCompositionSystem()                               — C2, croix fleurie, calice doré (tout en verre)
        val rosaceDesign: CompositionSystem = MedievalRosaceCompositionSystem(rotations = rosaceRotations)
        // <-- swap ici : palette (RosacePalettes, Rosace.kt). Les palettes de
        // la collection, une par dessin (à associer au dessin du même nom) :
        //   ROUGE_A, ROUGE_B1, ROUGE_B2, ROUGE_C2       — rouge (Passion, Pentecôte, martyrs)
        //   VIOLET_A, VIOLET_B1, VIOLET_B2, VIOLET_C2   — violet royal et or (Avent, Carême)
        //   VERT_A, VERT_B1, VERT_B2, VERT_C2           — vert émeraude et forêt (Temps ordinaire)
        //   MARIAL_MAJESTE_A, _B1, _B2, MARIAL_C2       — bleu marial (dévotionnel)
        //   NOEL_A, NOEL_B1, NOEL_B2, NOEL_C2           — blanc, ivoire et or (Noël, Pâques)
        //   NOIR_BLEUTE_A, _B1, _B2                     — noir bleuté et argent (défunts) ;
        //                                                 la C2 noire a sa propre recette (c2NoirRecipe)
        //   ROSE_A, ROSE_B1, ROSE_B2, ROSE_C2           — rose (Gaudete, Laetare)
        // Attention : pour une C2, l'aperçu de cette recette diffère légèrement
        // de l'export de la collection, qui passe par la recette des C2
        // (recetteC2, Collection.kt). Pour juger une C2, se fier à l'export
        // « d », ou afficher recetteC2(config, RosacePalettes.VERT_C2), etc.
        val rosacePaletteChoice = RosacePalettes.ROUGE_A
        // <-- swap ici : pierre du remplage (A et B ; C n'en a pas) :
        //   null                               — celle de la palette (claire)
        //   RosacePalettes.PIERRE_ANTHRACITE   — pierre sombre (#4A4743)
        //   rosacePaletteChoice.lead           — couleur des plombs : lecture « plombs seuls »
        val stoneOverride: ColorRGBa? = null
        // <-- swap ici : true = verre adouci (texture 0,10 ; stries 0,08 ;
        // opalescence 0,10), false = verre actuel (opalescence 0,05).
        val softGlass = false
        val rosaceDesignRecipe = config.copy(
            compositionSystem = rosaceDesign,
            segmentationSystem = RosaceSegmentationSystem(),
            curvatureAmount = 0.0,
            // Plombs de la palette. Largeur de référence 1,2 : le dessin A
            // l'emploie partout ; B et C en tirent leur hiérarchie (fins 0,6 ×,
            // secondaires 1 ×, structure 1,6 à 2,2 ×).
            leadStyle = config.leadStyle.copy(width = 1.2, color = rosacePaletteChoice.lead),
            glassStyle = if (softGlass) config.glassStyle.copy(textureStrength = 0.10, streakStrength = 0.08, opalescenceStrength = 0.10)
            else config.glassStyle.copy(opalescenceStrength = 0.05),
            rosacePalette = if (stoneOverride != null) rosacePaletteChoice.copy(stone = stoneOverride) else rosacePaletteChoice,
            // <-- swap ici : lumière directionnelle de la rosace (haut gauche
            // plus clair, bas droite plus sombre), en centièmes de clarté au
            // bord : null = celle de la palette (20 pour MARIAL_C2 et
            // VERT_C2, 24 pour les mariales A/B1/B2, 0 pour les autres) ;
            // un nombre (0.0, 10.0, 20.0…) la remplace, pour tous les dessins.
            rosaceLight = null,
            // Dessin C2 « Croix fleurie » : extrémités droites des plombs épais
            // qui s'arrêtent sur un plomb plus fin (sinon les bords de la croix
            // débordent dans l'hostie). Les autres dessins ne changent pas.
            trimLeadEnds = rosaceDesign is CrossFlowerRosaceCompositionSystem,
            printFormat = PrintFormat(300.0, 300.0, 300.0)
        )

        // ------------------------
        // C2 NOIRE (C2Noir.kt)
        // ------------------------
        // La version de la collection : croix argent foncé, lumière
        // directionnelle 10 (validée le 9 déc. 2026).
        val c2NoirRecipe = C2Noire.recette(config)


        // ------------------------
        // ORNEMENT EN VERRE CLAIR (rosace A ; 76 mm, impression UV opaque)
        // ------------------------
        // Seuls la pierre et les plombs, d'une même couleur, sont
        // imprimés : les pièces restent transparentes dans le PNG, et le verre
        // de l'ornement se voit à travers. Export (touche « e ») : 1800 × 1800 px
        // (76,2 mm à 600 ppp). Aperçu : les pièces prennent la couleur du fond
        // (ici un vert sapin).
        // <-- swap ici : finesse du trait (pierre et plombs étant de la même
        // couleur, les plombs élargissent la pierre de part et d'autre) :
        //   ornamentStone : épaisseur de la pierre (1,0 = dessin validé ; 0,8 ; 0,65 ;
        //                   pas en dessous de 0,65 : à 0,6, de petites pièces disparaissent)
        //   ornamentLead  : épaisseur des plombs (2,0 ≈ 0,26 mm imprimés ; 1,0 ≈ 0,13 mm)
        val ornamentStone = 0.8
        val ornamentLead = 1.0
        // <-- swap ici : couleur du trait (pierre et plombs, Rosace.kt) :
        //   RosacePalettes.VERRE_SABLE   — ivoire « verre sablé » #F4EFE6
        //   RosacePalettes.VERRE_ROUGE   — rouge de Noël #D7261E
        //   RosacePalettes.VERRE_OR      — ton doré mat #C9A23A
        //   RosacePalettes.VERRE_ARGENT  — ton argenté mat #C3C8CE
        val ornamentPalette = RosacePalettes.VERRE_ROUGE
        val ornamentRecipe = rosaceDesignRecipe.copy(
            compositionSystem = MedievalRosaceCompositionSystem(rotations = rosaceRotations, sizeRatio = 0.985, stoneScale = ornamentStone),
            rosacePalette = ornamentPalette,
            leadStyle = config.leadStyle.copy(width = ornamentLead, color = ornamentPalette.lead),
            rosaceClearGlass = true,
            backgroundColor = ColorRGBa.fromHex("#1E3B2A"),
            printFormat = PrintFormat(76.2, 76.2, 600.0)
        )



        // <-- swap ici : recette affichée et exportée.
        //   trefoilRecipe        — croix tréflée (grecque)
        //   celticRecipe         — croix celtique
        //   roundedRecipe        — croix rondouillarde (motif roundedPattern)
        //   rayFieldRecipe       — fond « champ de rayons » (carte de vœux…), format libre
        //   rosaceRecipe         — rosace rayonnante gothique (RosaceSchemes)
        //   rosaceDesignRecipe   — rosaces A, B1, B2, C2 (RosacePalettes)
        //   ornamentRecipe       — rosaces avec pierre et plombs seulement
        //   c2NoirRecipe         — rosace C2 noire de la collection (C2Noir.kt)
        //   config               — croix rayonnante (ou ange) définie ci-dessus
        val activeConfig = rosaceDesignRecipe

        // ------------------------
        // EXPORT
        // ------------------------
        //
        // Deux façons d'exporter :
        //
        // 1. Barre d'espace : capture rapide de la fenêtre telle
        //    qu'affichée (768×576) dans un dossier "screenshots/" —
        //    pratique pour juger un rendu vite fait, pas pour l'impression.
        extend(Screenshots())

        // 2. Touche "e" : rendu hors-écran à la résolution d'impression
        //    choisie ci-dessous, sauvegardé dans un dossier "exports/".
        //    C'est celui-ci qu'il faut utiliser pour du POD.
        //
        // Réglage actuel : 3600×2700px, soit 12×9 pouces à 300 DPI —
        // à ajuster selon le format réel demandé par Printful pour le
        // produit visé (aluminium ou tissu). Le ratio largeur/hauteur
        // reste 4:3, identique à l'aperçu (768×576) ; changer ce ratio
        // demanderait de revoir la composition, pas juste ces deux
        // nombres.
        // Fond « champ de rayons » : la taille de son format, fond perdu
        // compris (voir rayField plus haut).
        // Format d'impression (printFormat, plus haut) : sa taille en pixels.
        val rayFieldFormat = activeConfig.compositionSystem as? RayFieldCompositionSystem
        val printPx = activeConfig.printFormat
        val exportWidth = rayFieldFormat?.fullWidthPx ?: printPx?.widthPx ?: 3600
        val exportHeight = rayFieldFormat?.fullHeightPx ?: printPx?.heightPx ?: 2700

        keyboard.keyDown.listen {
            if (it.name == "e") {
                // Voir Export.kt : rendu hors-écran à fond transparent,
                // enregistré dans exports/vitrail-seed<seed>-<horodatage>.png
                exportHighResolution(
                    drawer = drawer,
                    config = activeConfig,
                    exportWidth = exportWidth,
                    exportHeight = exportHeight,
                    referenceWidth = width.toDouble()
                )
            }
            if (it.name == "d") {
                // EXPORT DE TOUTE LA COLLECTION (Collection.kt) : les 28 rosaces
                // (A, B1, B2, C2 dans les sept palettes), chacune dans sa version
                // la plus à jour, dans exports/collection/<Palette>_<Dessin>.png
                // (par exemple Vert_B1.png). La liste fait foi :
                // RosacePalettes.COLLECTION (Rosace.kt) et C2Noire (C2Noir.kt).
                // Les fichiers existants du dossier sont remplacés.
                //
                // <-- swap ici : TAILLE DES IMAGES DE LA COLLECTION, en pixels
                // (images carrées). 8268 px = 70 cm à 300 dpi (le plus grand
                // format vendu) ; 40 cm = 4724 px ; 50 cm = 5906 px.
                // Formule : cm ÷ 2,54 × 300. Toutes les épaisseurs (plombs,
                // texture du verre) suivent la taille : l'image est la même,
                // seulement plus détaillée.
                val tailleCollectionPx = 8268
                exportCollection(drawer, rosaceDesignRecipe, config, rosaceRotations, width.toDouble(), tailleCollectionPx)
            }
        }

        // ------------------------
        // RENDU (aperçu)
        // ------------------------

        extend {
            drawer.clear(activeConfig.backgroundColor)
            renderVitrail(drawer, activeConfig, width.toDouble(), height.toDouble(), 1.0)
        }
    }
}
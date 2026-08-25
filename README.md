# crawl-android

Le principe visuel du generique d'ouverture qui defile en perspective vers un
ciel etoile — en application Android native, plein ecran, avec un titre et un
texte entierement originaux (ni le nom, ni le logo, ni le script de la saga
qui a popularise cet effet ne sont repris ici : seule la technique visuelle,
generique et non protegeable, est reproduite).

## Ce que ca fait

- Une seule `Activity`, plein ecran immersif (barres systeme masquees), fond noir.
- Rendu sur un `SurfaceView` avec un **thread de dessin custom** — aucune librairie
  tierce, aucun asset image : etoiles et texte sont dessines a coups de
  `Canvas.drawCircle`/`drawText` avec `translate`/`scale`.
- **Ciel etoile** : ~130 etoiles qui scintillent independamment (phase et frequence
  propres a chacune), en boucle sur 10 secondes pour ne jamais perdre de precision
  meme apres des heures d'affichage.
- **Carton de titre** original ("TERMINAL LEGENDES"), qui s'efface en fondu.
- **Texte qui defile en perspective** : chaque ligne demarre son parcours a un
  instant different, puis retrecit et se rapproche de l'horizon selon une formule
  `echelle = 1 / (1 + t * k)` — la meme allure que l'effet de reference (rapide et
  gros en bas de l'ecran, lent et minuscule pres de l'horizon), sans jamais copier
  son texte.
- Le texte s'auto-adapte a la largeur de l'ecran (`fitTextSize`) : la ligne la plus
  longue est mesuree au chargement et la taille de police est reduite si besoin
  pour ne jamais deborder, quel que soit l'appareil.
- Boucle infinie : une fois le texte disparu a l'horizon, le titre revient.
- `FLAG_KEEP_SCREEN_ON` : l'ecran reste allume tant que l'app est ouverte.

## Build

```bash
./gradlew assembleDebug
# APK : app/build/outputs/apk/debug/app-debug.apk
```

Installation sur un appareil branche en USB :

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### APK pre-construit

Chaque push declenche le workflow **Build APK** (GitHub Actions), qui publie
`app-debug.apk` en artifact telechargeable depuis l'onglet *Actions* du depot.

## Caracteristiques techniques

| | |
|---|---|
| Langage | Kotlin |
| minSdk | 21 (Android 5.0) |
| targetSdk / compileSdk | 34 |
| AGP / Gradle | 8.5.2 / 8.7 |
| Dependances | `androidx.core:core-ktx` uniquement |

## Structure

```
app/src/main/java/dev/furax/crawl/
├── MainActivity.kt       # plein ecran, ecran allume, hote de la vue
└── CrawlSurfaceView.kt   # etoiles, generique, perspective, thread de dessin
```

### Reglages

Les constantes de rendu sont regroupees en haut de `CrawlSurfaceView.kt` :

| Constante | Role |
|---|---|
| `TITLE_DURATION_S` / `TITLE_FADE_S` | duree du carton de titre et de son fondu |
| `REVEAL_STEP` | delai entre le demarrage de deux lignes consecutives |
| `PERSPECTIVE_K` | vitesse a laquelle une ligne s'eloigne vers l'horizon |
| `CRAWL_TEXT` | le texte lui-meme (chaine multi-lignes, ligne vide = pause de paragraphe) |

## Licence

MIT.

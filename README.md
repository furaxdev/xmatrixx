# cmatrix-android

L'effet [cmatrix](https://github.com/abishekvashok/cmatrix) / [unimatrix](https://github.com/will8211/unimatrix)
— la pluie de caracteres facon Matrix — en application Android native, plein ecran.

<p align="center">
  <code>ｱ 7 ﾘ ﾂ 3 ﾈ ﾜ 9 ｻ ﾑ 1 ﾖ ﾗ 4 ｷ</code>
</p>

## Ce que ca fait

- Une seule `Activity`, plein ecran immersif (barres systeme masquees), fond noir.
- Rendu sur un `SurfaceView` avec un **thread de dessin custom** — aucune librairie tierce,
  aucun framework graphique : juste `Canvas.drawText` et de l'arithmetique.
- Chaque colonne tombe a sa **propre vitesse aleatoire** et possede sa propre longueur de trainee.
- Charset : **katakana japonais** (U+30A1..U+30FA) melanges a des **chiffres**, comme le vrai cmatrix.
- **Tete de colonne quasi blanche**, halo vert clair juste derriere, puis trainee qui fond
  vers le vert sombre et s'eteint dans le noir.
- **Scintillement** aleatoire des glyphes dans la trainee (le caractere change et s'illumine).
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
app/src/main/java/dev/furax/cmatrix/
├── MainActivity.kt        # plein ecran, ecran allume, hote de la vue
└── MatrixSurfaceView.kt   # grille, colonnes, thread de dessin, degrades
```

### Reglages

Les constantes de rendu sont regroupees en haut de `MatrixSurfaceView.kt` :

| Constante | Role |
|---|---|
| `GLYPH_DP` | taille des glyphes → densite de colonnes |
| `SPEED_MIN` / `SPEED_MAX` | vitesse de chute, en lignes par seconde |
| `TRAIL_MIN` / `TRAIL_MAX` | longueur de la trainee |
| `FLICKER_CHANCE` | frequence du scintillement |
| `RESPAWN_LEAD` | hauteur de relance d'une colonne → temps mort entre deux passages |
| `HEAD_COLOR` / `GLOW_COLOR` | couleurs de la tete et du halo |

## Licence

MIT.

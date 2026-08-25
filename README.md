# sl-android

Le classique gag unix [sl](https://github.com/mtoyoda/sl) (la faute de frappe sur `ls`
qui fait defiler un train) — en application Android native, plein ecran.

## Ce que ca fait

- Une seule `Activity`, plein ecran immersif (barres systeme masquees), fond noir.
- Rendu sur un `SurfaceView` avec un **thread de dessin custom** — aucune librairie tierce,
  aucun asset image : la locomotive, ses deux wagons et la voie sont entierement
  dessines a coups de `Canvas.drawRect`/`drawCircle`/`drawPath`/`drawLine`.
- **Roues physiquement correctes** : chaque roue tourne a sa propre vitesse angulaire
  (distance parcourue / son propre rayon), rayons differents donc vitesses de rotation
  differentes, comme un vrai train.
- **Bielle motrice et bielle d'accouplement** animees, reliees a un maneton qui orbite
  autour du centre des roues motrices.
- **Fumee** qui s'echappe de la cheminee, derive et se dissipe independamment du train
  (elle ne suit pas sa vitesse, elle reste en arriere comme une vraie fumee).
- La locomotive traverse l'ecran de gauche a droite, marque une pause, recommence —
  en boucle indefiniment.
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
app/src/main/java/dev/furax/sl/
├── MainActivity.kt        # plein ecran, ecran allume, hote de la vue
└── TrainSurfaceView.kt    # locomotive vectorielle, roues, fumee, thread de dessin
```

### Reglages

Les constantes de rendu sont regroupees en haut de `TrainSurfaceView.kt` :

| Constante | Role |
|---|---|
| `DESIGN_W` / `DESIGN_H` / `BASELINE_Y` | plan de construction de la locomotive (unites abstraites, mises a l'echelle a l'ecran) |
| `TRAIN_SPEED_SCREENS_PER_SEC` | vitesse, en fractions de largeur d'ecran par seconde |
| `PAUSE_MIN_MS` / `PAUSE_RANGE_MS` | pause entre deux passages |

Le train est une liste de `Wheel(cx, r, spokes, isDriver)` — modifier `wheels` dans
`TrainSurfaceView` change la composition (nombre de wagons, taille des roues, etc).

## Licence

MIT.

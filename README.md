# hollywood-android

Le faux ecran de "hacking" facon [hollywood(1)](https://github.com/dustinkirkland/hollywood)
— celui qu'on lance pour impressionner quelqu'un derriere son epaule — en application
Android native, plein ecran.

## Ce que ca fait

- Une seule `Activity`, plein ecran immersif (barres systeme masquees), fond noir.
- Rendu sur un `SurfaceView` avec un **thread de dessin custom** — aucune librairie tierce,
  aucun framework graphique : juste `Canvas.drawText`/`drawRect` et de l'arithmetique.
- **Six panneaux de terminal** disposes en grille (2x3 en portrait, 3x2 en paysage),
  chacun avec sa propre barre de titre et son propre rythme de mise a jour :
  - `nmap -sS -p- 10.13.37.0/24` — scan reseau : IP, ports ouverts, tentatives de bruteforce,
    exploits, avec quelques lignes qui virent au rouge (echecs) ou au jaune (`ACCESS GRANTED`).
  - `xxd /dev/mem` — hexdump defile en continu (offset, 16 octets en hexa, colonne ASCII).
  - `gdb -q --pid 4471` — desassemblage factice (adresses, mnemoniques x86, operandes).
  - `htop` — table de process qui se regenere entierement toutes les ~1s, triee par CPU.
  - `tail -f /var/log/auth.log` — un second flux de logs, meme moteur que le scan reseau.
  - `openssl enc -aes-256-cbc` — barre de progression avec sous-etapes qui defilent,
    qui boucle sur une nouvelle "tache" a chaque fois qu'elle atteint 100%.
- Curseur clignotant sur les panneaux de logs, pastille **REC** clignotante en haut a droite.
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
app/src/main/java/dev/furax/hollywood/
├── MainActivity.kt           # plein ecran, ecran allume, hote de la vue
└── HollywoodSurfaceView.kt   # grille de panneaux, generateurs de contenu, thread de dessin
```

### Reglages

Les constantes de rendu et les palettes sont regroupees en haut de `HollywoodSurfaceView.kt` :

| Constante | Role |
|---|---|
| `TEXT_DP` | taille du texte dans les panneaux |
| `PANEL_GAP_DP` / `OUTER_MARGIN_DP` | espacement entre panneaux et bord d'ecran |
| `BLINK_PERIOD_NS` / `REC_BLINK_PERIOD_NS` | frequence du curseur et de la pastille REC |
| `TASKS` / `STEPS` | intitules de la barre de progression |
| `PORTS` / `SERVICES` / `HOSTS` | vocabulaire du scan reseau |

Chaque panneau a son propre delai entre deux evenements (`update()` dans `HollywoodSurfaceView`),
directement dans le `when (panel.kind)` — c'est la qu'ajuster le rythme de chacun.

## Licence

MIT.

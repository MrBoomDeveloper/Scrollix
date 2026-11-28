---
name: material-icons
description: Add an icon from fonts.google.com/icons to shared/src/ui/icons as a Compose ImageVector. Use when a screen needs a Material symbol that the project does not have yet.
---

# Adding an icon from fonts.google.com/icons

The project draws its Material icons as generated `ImageVector`s in
`shared/src/ui/icons/`. Do not add `material-icons-extended` for one glyph.

## 1. Pick the symbol

<https://fonts.google.com/icons> — search the name (for example
`diamond_shine`), choose the **Outlined** style, and copy the symbol name from
the URL or the "Selected icon" panel. Names use snake_case.

## 2. Download the SVG

Material Symbols live in Google's repository, one file per style and weight:

```sh
curl -sL "https://raw.githubusercontent.com/google/material-design-icons/master/symbols/web/<name>/materialsymbolsoutlined/<name>_24px.svg"
```

Filled variants use `materialsymbolsfilled/<name>_fill1_24px.svg`. The result is
a single `<path d="…">` with a `0 -960 960 960` viewBox.

## 3. Generate the Kotlin file

Create `shared/src/ui/icons/<Name>Icon.kt` in the same style as
`DiamondShineIcon.kt`: `ImageVector.Builder` with a `960f` viewport, all paths
inside `group(translationY = 960f)` (that offset lifts the Symbol glyph onto the
canvas Compose expects), and the path data parsed by `addPathNodes` so the SVG
`d` string can be pasted verbatim.

Fill with `SolidColor(Color.Black)`; the call site sets `tint`.

## 4. Use it

```kotlin
Icon(
    imageVector = diamond_shine_icon,
    contentDescription = "Premium",
    tint = MaterialTheme.colorScheme.primary
)
```

Icons are `internal`, named `<symbol>_icon`, and loaded lazily so unused ones
cost nothing. Adapt the name: `diamond_shine` → `diamond_shine_icon` in
`DiamondShineIcon.kt`.

## 5. Verify

```sh
./kotlin build -m desktopApp
```

Check the glyph actually renders (a wrong viewport usually shows nothing or a
cropped shape).

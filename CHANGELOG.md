# Changelog

What changed in each version of myPlanet Lite for Android, newest first.

## 0.5.44 (2026-12-31)

### Added

- Links to a course, resource or team now open that item instead of the start screen.
  - A course opens its details, with the option to join it or to continue if already enrolled.
  - A resource opens in its viewer.
  - A team opens directly for its members. Anyone else sees it in the team list, where they can ask to join.
- Links copied from the Planet website also work, such as `/eng/resources/view/<id>` or `/spa/courses/view/<id>`. The app keeps the language chosen by the user.
- If the user has to log in first, the linked item opens after login.
- A message appears when the linked item is not on the connected server, or when there is no internet connection to open it.

### Changed

- Release builds are now shrunk, optimized and obfuscated with R8, as Google Play asks. Survey drafts saved with earlier versions still open.

### Fixed

- Two unit tests that could fail at random and make the `myPlanet-Lite test` job fail until it was run again.

### Google Play release notes

```text
<en-US>
Version 0.5.44

What's new:
• Links to courses, resources and teams open directly in the app
• Links copied from the Planet website also work
• If you need to log in first, the link opens afterwards

Also includes improvements and bug fixes.
</en-US>
<es-ES>

Versión 0.5.44

Novedades:
• Los enlaces a cursos, recursos y equipos se abren directamente en la app
• También funcionan los enlaces copiados desde la web de Planet
• Si necesitas iniciar sesión, el enlace se abre después

También incluye mejoras y correcciones de errores.
</es-ES>
<fr-FR>

Version 0.5.44

Nouveautés :
• Les liens vers les cours, ressources et équipes s’ouvrent directement dans l’application
• Les liens copiés depuis le site Planet fonctionnent aussi
• Si vous devez d’abord vous connecter, le lien s’ouvre ensuite

Améliorations et corrections de bugs incluses.
</fr-FR>
<pt-BR>

Versão 0.5.44

Novidades:
• Links para cursos, recursos e equipes abrem diretamente no app
• Links copiados do site do Planet também funcionam
• Se for preciso entrar na conta, o link abre em seguida

Também inclui melhorias e correções de bugs.
</pt-BR>
```

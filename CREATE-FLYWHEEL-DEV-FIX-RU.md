# AntiESP 1.20.1 — Create/Flywheel development runtime fix

## Почему внесено изменение

Предыдущий запуск прошёл регистрацию AntiESP Mixin и загрузку Create, но остановился при применении `flywheel.impl.mixins.json:MinecraftMixin`:

`@Shadow field f_91036_ was not located in net.minecraft.client.Minecraft`.

В журнале был обнаружен только вложенный `flywheel-forge-1.20.1-1.0.5.jar` из Create Jar-in-Jar. Для разработки Create официально рекомендует дополнительно подключать deobfuscated Flywheel API и runtime jar. Это позволяет ForgeGradle/NeoGradle использовать `flywheel-forge-1.20.1-1.0.5_mapped_official_1.20.1.jar` в dev-запуске вместо SRG-варианта из вложенной зависимости.

## Изменённые файлы

- `build.gradle`: добавлены `compileOnly` Flywheel API и `runtimeOnly` Flywheel Forge runtime через `fg.deobf`.
- `gradle.properties`: добавлено `flywheel_version=1.0.5`.

AntiESP mixin-классы, Create integration classes, Mixin JSON, `mods.toml` и базовую защиту не менял.

## Проверка в Windows PowerShell

Из корня проекта:

```powershell
java -version
.\gradlew.bat --no-daemon --no-configuration-cache clean build
.\gradlew.bat --no-daemon --no-configuration-cache runClient
```

В `run\client\mods` для первичной проверки оставь только `create-1.20.1-6.0.8.jar`. Убери временно NeoForge-only `advanced-xray-neoforge-21.0.0.jar` и `spark-1.10.124-neoforge.jar` из Forge dev-профиля.

В логе ожидается, что среди найденных модов появится deobfuscated Flywheel runtime, обычно с суффиксом `_mapped_official_1.20.1.jar`, а при наличии двух копий Forge выберет mapped Flywheel для mod id `flywheel`.

Если снова будет `f_91036_`, пришли строки вокруг:
- `Found mod file ... flywheel`
- `Found 2 mods for first modid flywheel`
- `Selected file ... flywheel`
- `Remapping refMap flywheel.refmap.json`
- следующую ошибку Mixin целиком.

## Статус

Это исправление dev runtime зависимости, а не доказательство успешного запуска. Полную сборку и игровой запуск этого архива в текущей среде не выполнял: отсутствует доступ к Maven DNS. Production JAR не создавался.

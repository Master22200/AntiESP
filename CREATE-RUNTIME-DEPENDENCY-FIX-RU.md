# AntiESP 1.20.1 — исправление дублирования Registrate в runClient

## Причина

В предыдущем запуске одновременно присутствовали два модуля, экспортирующих `com.tterrag.registrate.builders`:

- `Registrate-MC1.20-1.3.3_mapped_official_1.20.1.jar` — mapped Gradle dependency;
- `Registrate-MC1.20-1.3.3.jar` — вложенная Jar-in-Jar копия из полного Create release JAR в `run/client/mods`.

Из-за этого Java ModuleLayer останавливался с `ResolutionException`. Это не ошибка AntiESP Mixin и не ошибка Create contraption hooks.

## Что изменено

- Create dependency `compileOnly fg.deobf(...:slim)` изменена на `implementation fg.deobf(...:slim)`.
- `:slim` — dev artifact без вложенных release Jar-in-Jar зависимостей; Create загружается из Gradle mapped runtime.
- Добавлен контроль в `verify-create-integration.ps1`, чтобы не вернуть `compileOnly` для Create.
- Ponder/Flywheel/Registrate mapped зависимости сохранены.
- Код AntiESP, Mixin и защита руды/контейнеров не менялись.

## Обязательное действие перед runClient

Переместить полный `create-1.20.1-6.0.8.jar` из `run/client/mods` в резервную папку. Не удалять его из обычного игрового профиля: он нужен игроку при обычном запуске Minecraft.

```powershell
$mods = '.\run\client\mods'
$backup = '.\run\client\mods-disabled'
New-Item -ItemType Directory -Force -Path $backup | Out-Null
Move-Item (Join-Path $mods 'create-1.20.1-6.0.8.jar') $backup -ErrorAction SilentlyContinue

.\gradlew.bat --no-daemon --no-configuration-cache clean build
.\scripts\verify-create-integration.ps1
.\gradlew.bat --no-daemon --no-configuration-cache runClient
```

## Какой результат ожидать

В `runClient` должен быть обнаружен Create из Gradle mapped dependency, например artifact с `slim_mapped_official` в имени/пути. Не должно быть одновременно двух источников Registrate (mapped Gradle jar и nested Jar-in-Jar release jar).

Проверка ZIP/изменений не равна runtime-проверке. Стабильность Create-интеграции подтверждается только успешным запуском и игровыми тестами контрапции.

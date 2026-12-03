# Исправление MixinExtras для Create 6.0.8 (Forge 1.20.1)

## Диагноз

После перехода на Create `slim` и mapped-зависимости Create/Ponder/Flywheel/Registrate старт доходит до mixin `create.mixins.json`, но падает с:

```text
ClassMetadataNotFoundException: com.llamalad7.mixinextras.injector.wrapoperation.Operation
```

Slim-артефакт Create не содержит встроенные Jar-in-Jar библиотеки. В частности, в dev runtime отсутствовала MixinExtras Forge 0.4.1.

## Изменение

В `build.gradle` добавлены рекомендованные Create для Forge 1.20.1 зависимости:

```gradle
compileOnly(annotationProcessor("io.github.llamalad7:mixinextras-common:0.4.1"))
implementation("io.github.llamalad7:mixinextras-forge:0.4.1")
```

Первая предоставляет common API annotation processor/compile-time, вторая — runtime-классы и сервис MixinExtras для dev-запуска. Maven Central уже объявлен в repositories.

Обычный full Create JAR для игрового профиля уже включает MixinExtras через Jar-in-Jar; вручную класть вторую копию MixinExtras в `mods` не нужно. В production JAR AntiESP эта библиотека не встраивается.

## Проверка

```powershell
.\gradlew.bat --no-daemon --no-configuration-cache clean build
.\scripts\verify-create-integration.ps1
.\gradlew.bat --no-daemon --no-configuration-cache runClient
```

Успех этого патча ещё не доказывает, что все Create Mixin применились или что игровая защита контрапций работает. Нужно проверить запуск и затем провести сценарии движения, изменения блока и разборки контрапции.

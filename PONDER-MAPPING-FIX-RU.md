# AntiESP 1.20.1 — исправление dev namespace для Ponder

## Наблюдение из пользовательского запуска

- Flywheel больше не падает на `MinecraftMixin`; лог показывает выбранный `flywheel-forge-1.20.1-1.0.5_mapped_official_1.20.1.jar`.
- Следующая ошибка: `ponder-common.mixins.json:client.WindowResizeMixin`, `@Shadow field f_90990_ was not located in net.minecraft.client.Minecraft`.
- Ponder найден как вложенная зависимость Create (Jar-in-Jar).

## Причина

Dev-проект добавлял отдельный mapped Flywheel, но не добавлял mapped Ponder. В итоге dev-run продолжал использовать Ponder из вложенного Create JAR, а его Mixin refmap/символы не соответствовали official-mappings рабочей среды.

Официальная инструкция Create для Forge 1.20.1 указывает зависимости `implementation(fg.deobf("net.createmod.ponder:Ponder-Forge-..."))` и `implementation(fg.deobf("com.tterrag.registrate:Registrate:..."))`, а также версии Ponder `1.0.91` и Registrate `MC1.20-1.3.3`.

## Изменения

- Добавлен Maven `https://maven.ithundxr.dev/mirror` для Registrate.
- Добавлен `implementation fg.deobf(Ponder-Forge-1.20.1:1.0.91)`.
- Добавлен `implementation fg.deobf(Registrate:MC1.20-1.3.3)`.
- Flywheel mapped dependency и Create integration mixins не менялись.
- Sable и Aeronautics не подключались.
- Код AntiESP/контрапций не менялся.

## Статус

Это обоснованное исправление конфигурации dev-зависимостей, но не подтверждённый runtime fix до повторного `runClient`. Успешная сборка сама по себе не подтверждает применение Ponder Mixin.

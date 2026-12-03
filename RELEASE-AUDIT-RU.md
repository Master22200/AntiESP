# AntiESP 1.20.1 — аудит перед релизом

Дата аудита: 2026-11-29
Целевая платформа: Minecraft 1.20.1, Forge 47.1.x, Java 17.
Интеграция: Create 6.0.8 (optional). Sable/Aeronautics исключены.

## Исправлено в этом кандидате

1. **Входящие пакеты добычи руды.** До этой правки Mixin на `handlePlayerAction` запрещал прямую добычу скрытых контейнеров, но не скрытой руды. Теперь скрытая руда определяется по авторитетному серверному состоянию и текущей персональной видимости; действие отменяется, а клиенту повторно отправляется маскирующее состояние.
2. **Нет синхронной загрузки чанков в сетевых проверках.** Добавлены общие чтения `getLoadedChunk/getLoadedBlockState/getLoadedBlockEntity`. Обработчики добычи/взаимодействия, block-destruction, particles, sounds и Create disassembly hook используют только уже загруженные чанки. Для недоступного чанка применяется fail-closed поведение там, где это нужно для защиты.
3. **Закрытые двери, люки и калитки.** В LOS они больше не считаются прозрачными безусловно: проход возможен только при `OPEN=true`. Железные решётки и bell сохраняют отдельную политику прозрачности.
4. **Двойной вызов scheduler контейнеров.** `BarrelVisibilityManager` теперь обрабатывает PlayerTick и ServerTick только на `Phase.END`, не на обеих фазах.
5. **Очистка sealed cache.** При UnWatch кэш очищается по точному набору руд, отслеживавшихся этим игроком в выгруженном чанке. Больше нет полного `keySet().removeIf` по всему per-level cache на каждый UnWatch. Проверки руды и шести соседей используют только уже загруженные чанки.
6. **Перезагрузка datapack tags.** Кэш определения руды очищается после `TagsUpdatedEvent.SERVER_DATA_LOAD`; используется concurrent map, потому что в singleplayer tags update может происходить на клиентском потоке.
7. **Область релиза.** Удалены Sable companion source/JAR service classes, inactive Sable Mixin config и dependency declaration. `SableOreIntegration` оставлен только как dependency-free no-op facade для общих вызовов. Aeronautics не подключён.
8. **Release metadata.** Public display name: `AntiESP (Anti-Xray Protection)`; внутренний mod ID остаётся `antiesp`. Добавлен корректный README, отражающий реальное поведение Create и явное исключение безопасности для руды в движущихся контрапциях.

## Аудит сетевых путей

| Направление | Путь | Состояние по исходникам |
|---|---|---|
| Server -> client | Initial `ClientboundLevelChunkWithLightPacket` | Персонализируется отдельной копией чанка; серверный LevelChunk не мутируется. |
| Server -> client | `ClientboundBlockUpdatePacket` | Проходит через packet sanitizer. |
| Server -> client | `ClientboundSectionBlocksUpdatePacket` | Copy-on-write через codec; при невозможности создать копию пакет не отправляется. |
| Server -> client | `ClientboundBlockEntityDataPacket` | Проверяется против загруженного серверного чанка и видимости контейнера. |
| Server -> client | `ClientboundBlockEventPacket` | Проверяется; при отсутствии loaded chunk — подавляется. |
| Server -> client | `ClientboundLevelEventPacket` | Event 2001 проверяется по пакетному state ID и авторитетному серверному состоянию. |
| Server -> client | Particles / Sound | Блочные частицы и известные container sounds санитизируются; неизвестные/unloaded container positions fail closed. |
| Server -> client | `ClientboundBundlePacket` | Рекурсивно санитизируются child packets. |
| Server -> client | `ClientboundExplodePacket` | **НЕ фильтруется. Блокер релиза:** пакет содержит список `BlockPos` затронутых блоков; TNT/крипер могут раскрыть координаты скрытых руд/контейнеров. |
| Server -> client | Item entity spawn/metadata | **Не подтверждено/не фильтруется по происхождению от скрытого блока. Блокер для explosion/drop сценариев:** выпавший из скрытой руды предмет может раскрыть её. |
| Client -> server | `ServerboundPlayerActionPacket` | Скрытые контейнеры и скрытая руда блокируются до vanilla обработки; для скрытой руды отправляется персонализированная коррекция блока. |
| Create -> client | Contraption spawn NBT / block-change payload | Намеренно не маскируются: настоящая руда видна всем наблюдателям движущейся контрапции. Это осознанное исключение. |

## Оставшиеся риски и ограничения

1. **Create security trade-off.** По выбору пользователя Create payloads передают реальное состояние руды всем наблюдателям. Клиентский X-Ray может прочитать такую руду в движущейся контрапции. После разборки применяется обычная защита.
2. **Объём container scan.** `BarrelVisibilityManager.updatePlayer()` всё ещё проходит все отслеживаемые контейнеры игрока при dirty update; каждый контейнер может выполнять несколько sample rays и DDA шагов. Phase END fix устраняет двойной запуск, но не вводит time-sliced per-container budget. Это нужно измерить на больших базах; не менять scheduling без профиля, чтобы не нарушить своевременное обновление видимости.
3. **Ore proximity scan.** Физическая близость проверяет до 5×5×5=125 позиций на игрока за тик. LOS и candidate processing ограничены бюджетами, но нагрузка суммируется по игрокам. Нужен spark-профиль на 1, 5 и 10 игроках.
4. **Остаточные side channels.** `ClientboundExplodePacket` и item-entity spawn/metadata не фильтруются по персональной видимости и блокируют публичный релиз до отдельного решения. Произвольные custom packets и пользовательские mod-specific sound/particle protocols также нельзя универсально фильтровать без интеграций. Проверять конкретный модовый пакет отдельно.
5. **Защита контейнеров не математически универсальна для любого мода.** Registry/BlockEntity-family heuristics покрывают стандартные chest/barrel/shulker/vault families; каждый новый контейнерный мод требует compatibility test.
6. **Датапак-теги.** Cache invalidation добавлена, но требуется runtime тест с изменением `forge:ores` tag на datapack reload.
7. **Forge range.** Метаданные сейчас ограничивают Forge диапазоном `[47.1.5,47.2)`. Релиз должен указывать протестированную версию Forge 47.1.106; расширять диапазон до 47.4.x без отдельного теста не следует.

## Статус подтверждения

Из пользовательских игровых проверок до этого аудита: Java 17 clean build проходит; Create 6.0.8 запускается; реальная руда видна внутри движущихся контрапций; после полной разборки руда возвращается; `pack.mcmeta` warning устранён.

Этот кандидат ещё требует новой Java 17 clean build, прохождения `scripts/verify-release.ps1`, запуска без Create и с Create, а также прохождения `RELEASE-TEST-PLAN-RU.md`. **Публичный релиз заблокирован пунктами B1–B4 в `RELEASE-BLOCKERS-RU.md`**: взрывной пакет, item drops, полный multiplayer security matrix и performance profile. Статический аудит не является доказательством новых исправлений runtime.

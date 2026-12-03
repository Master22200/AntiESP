# Изменение Create: настоящая руда во время движения

## Запрошенное поведение

Настоящая руда должна отображаться всем игрокам, наблюдающим за движущейся контрапцией Create.

## Изменения

- Удалён `CreateAbstractContraptionEntityMixin`: он больше не переписывает spawn NBT контрапции.
- Удалён `CreateContraptionBlockChangedPacketMixin`: он больше не заменяет руду в Create block-change packet.
- Из `CreateContraptionIntegration` удалён `sanitizeSpawnData` и код замены палитры руды.
- В `antiesp.create.mixins.json` оставлен только `CreateContraptionMixin`.
- Хук после `Contraption.addBlocksToWorld` сохранён: после разборки проверяются фактические серверные состояния руды и вызывается `OreVisibilityManager.onCreateOreRestored(...)`.

## Что не менялось

- `OreVisibilityManager` и общая модель видимости.
- `PersonalizedChunkSerializer` и базовая персонализация обычных чанков.
- Защита контейнеров и стандартные сетевые санитайзеры.
- Gradle-зависимости Create / Ponder / Flywheel / Registrate / MixinExtras.
- Не подключались Sable и Aeronautics.

## Осознанный компромисс безопасности

Пока контрапция движется, клиенты получают настоящие BlockState руды. X-Ray-мод может прочитать их из клиентских данных. Это намеренное поведение по требованию пользователя. После разборки обычная персональная защита должна возобновляться.

## Проверка

Проверить сборку, отсутствие двух удалённых Mixin-классов в production JAR, регистрацию только `CreateContraptionMixin`, затем выполнить тесты движения, block-change packet, двух наблюдателей, разборки и повторной загрузки мира.

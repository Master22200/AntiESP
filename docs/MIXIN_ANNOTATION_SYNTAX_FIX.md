# Mixin annotation syntax correction

Java does not allow an annotation's single-element shorthand argument to be
combined with additional named members. Therefore this is invalid:

```java
@Mixin(Target.class, remap = false)
```

Use the named `value` member instead:

```java
@Mixin(value = Target.class, remap = false)
```

This correction was applied to:

- `ClientboundLevelChunkPacketDataAccessor.java`
- `ClientboundSectionBlocksUpdatePacketAccessor.java`
- `PlayerChunkSenderMixin.java`
- `ServerCommonPacketListenerImplMixin.java`
- `ServerGamePacketListenerImplMixin.java`

All other `@Mixin` annotations were inspected. The release verification script
now rejects positional `@Mixin` arguments whenever additional named members
are present.

After replacing the project sources, run from the project root:

```powershell
.\gradlew.bat --no-daemon --no-configuration-cache clean build
python scripts\verify_release_artifact.py --jar build\libs\antiesp-1.0.0-all.jar
```

If the project does not have a working Gradle Wrapper but Gradle 9.2.1 is
installed, use:

```powershell
gradle --no-daemon --no-configuration-cache clean build
python scripts\verify_release_artifact.py --jar build\libs\antiesp-1.0.0-all.jar
```

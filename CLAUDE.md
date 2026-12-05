# CLAUDE.md

This file captures only what cannot be inferred from the codebase itself.

## Rules for editing this file

Both developers and AI agents are expected to add entries as they encounter surprises.

- **Add an entry** when you encounter something unexpected: a build quirk, a non-obvious constraint, a dependency gotcha, or any behavior that would surprise the next agent or developer.
- **Add an entry** when a developer flags an anti-pattern produced by AI — describe the anti-pattern and the preferred alternative.
- **Do not** add codebase overviews, directory listings, or anything discoverable by reading the source.
- Keep entries concise: the lesson and its non-obvious *why*, grouped under a heading if a theme emerges.
  Name a symbol or test as a pointer, but don't restate what its source comment already says.

## Conventions

### Markdown authoring

Markdown files use [semantic line breaks](https://sembr.org/):
break a line after a sentence,
and optionally at clause boundaries within a long sentence,
so that diffs stay meaningful and reviewable.

There is no column width limit —
never reflow or hard-wrap a paragraph to fit some character count.
Modern editors soft-wrap Markdown visually,
see [DEVELOPMENT.md](DEVELOPMENT.md#markdown-soft-wrapping-in-the-ide) for how to enable it.

### Tests

- **Write the failing test first.**
  For any newly found bug, edge case or use case, add a test that reproduces it *before* touching the implementation, watch it fail, then make it pass.
  Add it at the narrowest level that exercises the behavior — an end-to-end test can pass while the bug hides in an untested combination.
  Scratch tests used to probe behavior are fine, but replace them with a named regression test before finishing.
- Tests keep the `// given`, `// when`, `// then` comment structure — AI agents tend to omit it.
  In a functional-style test where the setup is inlined into the action, `// given` may be omitted, but `// when` and `// then` stay.
- Exception: the tests in `KotlinIntrospectorTest` exercising a single `resolver.resolve(…)` / `resolver.search(…)` call are kept compact —
  no `// when` / `// then` and no intermediate variable, the assertion is chained on the call itself:
  `resolver.resolve(…) sameAsKotlin """…"""` for a snapshot,
  `resolver.resolve(…) should { have(…) }` for partial checks,
  and `assertFailsWith<…> { resolver.resolve(…) } should { have(message == …) }` for an expected exception.
  There are dozens of them, and the structure comments would only add noise; a comment explaining *why* the output looks the way it does may stay above the call.
- Assert a boolean expression with `assert(expr)` from `com.xemantic.kotlin.test` — it is power-assert-instrumented in `build.gradle.kts`, so a failure prints every subvalue of the expression.
  Do not fall back to `assertEquals` / `assertTrue` / `assertNotNull` from `kotlin.test`, which discard that information.
- Never assert on wall-clock time (a ratio or a bound): tests run under whatever CI load there is, and fail with no code change.
  To guard against, say, quadratic backtracking, feed an input large enough that the regression hangs for minutes while the correct code takes milliseconds.

### Working with AI agents

- In Claude Code "auto mode", never commit on your own — leave the changes in the working tree so the developer can review the diff first, and commit only when explicitly asked.
- The copyright year range (e.g. 2025-2026) is applied on autosave — a new file uses only the current year.

## Known gotchas

- After upgrading the Gradle wrapper, `test` may fail with `NoSuchFileException: build/test-results/test/binary/in-progress-results-generic.bin`, because the results of the previous Gradle version are stale — delete `build/test-results` (or run `clean`) and retry.
- After a fresh Gradle daemon starts, the first build reports `configuration cache cannot be reused because file '.../caches/jreleaser/jreleaser/<version>/marker.txt' has changed` —
  the JReleaser plugin bumps a banner counter in that file behind Gradle's back on every configuration,
  so the cache is invalidated once per daemon lifetime and reused normally afterwards; it is harmless.

- The Gradle configuration cache is enabled (`gradle.properties`), so a task action (`doLast { … }`) must not call a function declared in the build script — the script object is not serializable.
  Inline the logic or move the helper into `buildSrc` / an included build, and register tasks with `tasks.register(...)` rather than the `by tasks.registering` delegate.

- kotlin-reflect 2.5 describes the members of Java classes by a new implementation, differing from what kotlinc 2.5.0 sees:
  it drops a redundant projection, like `Comparable<T>` of `Comparable<? super T>` (`restoreJavaProjections`),
  enhances a Java override of `accept(T)` of `Consumer<T>` as taking `T`, not `T!` (`takesInheritedJdkEnhancement`),
  renders the parameter of a Java override of a Kotlin `MutableList` member as `MutableList`, while its classifier is `List` (`takeOverriddenMutableCollections`),
  and tells no annotations, nor the synthetic "not fully supported" deprecation, of the members of some built-in types, like `Char`, `Boolean` or `Enum`, while `Int` and `String` keep them —
  see `CONSIDERED_JDK_METHODS` and the annotations read from `.kotlin_builtins`.
  Judge such a shape by kotlinc, never by kotlin-reflect.

- kotlin-metadata-jvm reads the module name the compiler omits from the metadata (the default `main`) back as `KmClass.moduleName == "main"`, not `null` —
  so unrelated default-named modules both report `"main"`, and a `null` check cannot detect the default module name.

- In a function type the `suspend` modifier precedes the context parameters: `suspend context(Ctx) () -> Unit` —
  the `context(Ctx) suspend () -> Unit` order, which the GitHub issues used, does not compile.

- kotlin-reflect reports a synthetic `@Deprecated("This member is not fully supported by Kotlin compiler, …")` on the JDK members of the built-in types newer than the mapped ones, like `String.strip()` or `describeConstable()`,
  mirroring the K1 warning, but 2.5 only on some built-in types; K2 rejects them outright, see `isUnsupportedJvmOnlyFunction`.

- Reflecting the members of a class one by one does not get around a missing parameter type, see `reflectedMembersFile`.

- A mapped Java interface named directly as a supertype, like `abstract class X : java.util.Collection<String>`, keeps its Java members in K2, but inconsistently:
  `java.util.Collection`, `java.util.Map` and `java.lang.CharSequence` have only the Java functions (`size()`, `keySet()`, `length()`, no `size`, `keys`, `length`),
  `java.util.List` and `java.util.Set` have the `size` property and no `size()`, and `java.util.Map.Entry` has both `key` and `getKey()` —
  so `reflectedJavaClass` keeps a table of the Java-viewed ones (`JAVA_VIEWED_BUILTIN_INTERFACES`), verified with kotlinc 2.4.21 and 2.5.0.

- A mistyped `val x: Int = x.put(z = 1)` reports only the type mismatch, hiding `no parameter with name 'z' found` and the prohibited names —
  probe a named call with `val x: Any? = …`, and its type by a call of its own.

- When probing kotlinc, a probe file with many errors can leave out some of them, like an `unresolved reference` of a later call,
  so a call reported as compiling there may not compile — confirm such a shape in a file of its own,
  assigning the call to a mistyped `val x: Int = …`, whose error names the type it resolves to.

- A call cannot tell whether kotlinc merges two inherited members of the same signature: K2 drops equivalent candidates instead of reporting an ambiguity.
  Probe it with a concrete class inheriting a Java implementation and a Kotlin abstract member — `does not implement abstract member` means they stay apart.
  The rule is by JVM parameter types, see `isMergedJvmParameter`.

- When probing kotlinc with Java fixtures, compile the Java sources with javac first and pass the classes on the classpath:
  K2 analyzing `.java` sources next to the Kotlin ones crashes in supertype resolution (`ClassCastException`) on shapes like `interface J extends KG<String>` where `KG<T> : R<Array<T>>`,
  and erases a raw Kotlin supertype of a Java source differently, like `T : CharSequence` to `Any` instead of `CharSequence` —
  so the Gradle test build, compiling both together, rejects some fixtures which kotlinc accepts against compiled Java classes.

- The test classpath resolves `org.jetbrains:annotations` to 26.x, of both the declaration and the `TYPE_USE` targets, not the 13.0 the standard library depends on —
  javac writes the `@NotNull String[]` of a fixture also as a type annotation of the elements, so a kotlinc probe of the fixtures must compile against the same version.

- A Java test fixture implementing a Kotlin member deprecated as `HIDDEN` cannot mark it `@Override`, see `JavaPrimitiveAndBoxedHiddenPut`.

- A Java test fixture cannot refer to a Kotlin class of the same source set whose supertype takes a `T & Any`, like `interface NotNullBox<T> : Box<T & Any>`:
  K2 fails on it with `Unexpected type: class ConeDefinitelyNotNullType` (`FirJavaElementFinder`), while compiling the Kotlin sources —
  such a class goes to a source set compiled before, see `PlatformBoxes.kt` of `otherModuleTestFixtures`.

- Two supertypes of the same class with different type arguments compile only when one of them is reached through Java,
  like `Box<List<String>>` next to `Box<List<String!>>` — two Kotlin ones are rejected (`has inconsistent values`),
  so a sweep of supertypes reached through several paths needs Java fixtures.

- A `null` call tells nothing of the member when a standard library extension accepts it, like `contains(element: T)` of `Iterable`, `remove(key, value)` or `getOrDefault` of `Map` —
  `x.getOrDefault("", null)` compiles on a `HashMap<String, String>` subclass through the extension.
  Probe the member only, shadowing the extension by one of the same name in the probe's own package, returning a marker type.

- When probing kotlinc with an internal declaration of another module, give the modules different `-module-name`s,
  as both are `main` otherwise, and the internal one is visible —
  while a public member of an internal class is visible anyway through a public subclass, like a Java one, which needs no suppressed error.

- A Java method and a Kotlin member of unrelated supertypes, of the same JVM signature, are merged only when their Kotlin types agree but for the platform ones:
  a Java `accept(@NotNull String)` next to a Kotlin `accept(s: String?)` is rejected with `inherited platform declarations clash`, so such a join is no valid fixture.

- kotlinc 2.4.21 and 2.5.0 reject an enum entry named `entries` (`conflicting declarations`, KT-48872), also one deprecated as `HIDDEN`,
  so the entry shadowing the `entries` property can be neither probed, nor compiled as a fixture.

- `CallInference` models the constraint system of K2 after the compiler sources
  (`VariableReadinessCalculator`, `ConstraintIncorporator`, `ResultTypeResolver`, `NewCommonSuperTypeCalculator`, tag `v2.4.21`),
  not after probes: the rules of the order the type parameters are fixed in, derived from probes, regressed in every round (#268, #292).
  Change it only against a sweep of extension shapes × receivers judged by kotlinc, comparing the listings before and after.
  It models language version 2.4: kotlinc 2.5.0 judges as 2.4.21 with `-language-version 2.4`, but not at its default 2.5,
  where `EliminateSecondKindIncorporation` and `DontIgnoreUpperBoundViolatedOnImplicitArguments` (tag `v2.5.0`) change verdicts:
  a type parameter fixed by its upper types violating a self-referring bound is inferred with a captured self type,
  so `fun <T : Comparable<T>> Consumer<T>.f()` compiles on a `Consumer<List<String>>` of `Consumer<in T>`,
  while a violated bound of an inferred type parameter is an error, like of `<A : Comparable<A>, B : A, C : A> BiConsumer<B, C>`
  on a `BiConsumer<Plain, Any>` — not modelled yet.

- kotlinc reports a violated bound of an inferred type parameter only as a warning,
  when a type parameter of the same call is inferred as an empty intersection, like `Int & String`, itself only a warning —
  so `x.ext()` compiles with `A` inferred as `Any` for `A : Comparable<A>`.
  A probe compiled with `-nowarn` does not tell the two apart.
  This, and the next three entries, hold for kotlinc 2.4.21, and 2.5.0 with `-language-version 2.4`, see the `CallInference` entry for 2.5:
  there `fun <V, T : Map<T, V>> BiSink<V, T>.f()` on a `BiSink<String, String>` compiles with no warning.

- With a type argument given explicitly, like `x.ext<_, Nothing, _>()`, kotlinc reports the violated bound of an inferred type parameter
  as an error also next to an empty intersection, unlike when all of them are inferred, see `CallInference` —
  at language version 2.5, `x.g<Int, _, _>()` of `fun <W, V, T : Map<T, V>> BiSink<V, T>.g()` compiles on a `BiSink<String, String>`.

- When judging a sweep by calls with explicit type arguments, give explicitly only what the README convention takes as given:
  a `W` of `W : U`, or an `E` of `T : List<E>`, is judged by `x.ext()` alone (#343),
  though kotlinc says `cannot infer type for type parameter 'E'. Specify it explicitly.`
  Never count a call compiling only with `Nothing` (#366): `x.ext<Nothing, _>()` of `<A : Comparable<A>, B : A> Sink<B>.ext()`
  compiles on nearly any contravariant receiver.
  A type parameter which neither the receiver nor a bound refers to may be given explicitly with a declarable type, as the next entry tells (#423).

- A plain `x.ext()` rejected by kotlinc does not tell that the extension cannot be called:
  a type parameter which neither the receiver nor a bound refers to, like `U` of `fun <T : Comparable<T>?, U : T> Ct<T & Any>.ext()`,
  given explicitly, changes what the ones its bound refers to are inferred as — `x.ext()` fails on a `Ct<String>` with `inferred type is 'String?'`, while `x.ext<_, String>()` compiles.
  A probe judging an extension not callable must give such type parameters explicitly too, with declarable types, but not the ones the receiver refers to —
  so #334 lists this platform-type shape, `x.ext<_, String>()` on a `TypedJavaStringSink`, as the `W` of `W : U` above is inferred (#423).
  At language version 2.5, a contravariant `Ct<in T>` of `Ct<String>` compiles `x.ext()` itself, also without `U`.

- A kotlinc crash, like `IllegalStateException: Arguments depth is too high` (see `matchesOnce`, still in 2.5.0), ends the whole compilation:
  a batch probe reports one such row per run, with no `error:` line, so keep the classes causing it out of a batch.

- Whether kotlinc crashes (`Arguments depth is too high`) is not told by the path the model takes to its verdict,
  see `constrainsSubtypeOfIntersection`, `tellSubtypesInferredFrom` (#376).
  No rule over the list of witnesses tells a row kotlinc crashes on, like one of "no witness skipped as `Nothing`":
  the `Nothing` witness is generated, and skipped, wherever a class type parameter is in the matched supertype —
  the rule hiding such rows is the one of the single witness an invariant position pins a type parameter to, see `pinnedTypeArguments` (#399, #423).

- In a kotlinc probe `import java.util.function.*` does not bring `Function`: the default import of `kotlin.Function` wins over a star import,
  so `Function<String, String>` fails with `one type argument expected` — import `java.util.function.Function` explicitly.

- A Java subclass of a JDK class which kotlin-reflect cannot describe, like of `java.util.LinkedHashSet`, cannot simply keep its overrides
  of the members of the built-in types when converted, see `javaMembersOf`: they would be listed as taking platform types,
  like `addAll(Collection<out String>?)` or `removeIf(Predicate<in String>?)`, while kotlinc rejects `addAll(null)` and `removeIf(null)` there,
  as kotlin-reflect tells of the same subclass of `java.util.TreeSet`.

- K2 enhances a method a Java class inherits without declaring it, by the methods of its other supertypes, like an override,
  but only where the inherited one tells nothing, and not in a Kotlin class joining the same supertypes — see `joinedParameterNullability`.
  A probe of it: `val r: Marker = x::bar` names the function type with its platform types, like `KFunction1<String!, Unit>`.

- kotlinc 2.4.21 rejects `rec<String>(null)` of a Java `<T extends Comparable<T>> void rec(T t)` with `actual type is 'Nothing?', but 'String!' was expected`,
  though the message names a platform type, but accepts `rec<BigDecimal>(null)`, or a Java `JCS implements Comparable<JCS>`:
  the verdict depends on who declares the type argument, not on the bound, so probe such a shape with Java-declared type arguments too —
  see `givenTypeVariableNames`.
  kotlinc 2.5.0 accepts `rec<String>(null)` too, as the listing, taking `T` as a platform type, renders it —
  at its default language version 2.5 only, with `-language-version 2.4` it still rejects it.

- Telling the relocation right is not enough where a package is relocated onto the name of another relocated one,
  like `p/lib/sub/` to `p/lib/` next to `p/lib/` to `p/lib/old/`, so that a JVM method equals another signature by identity:
  a type of a Java member is matched by both its JVM name and the name the relocation translates it back to (`unlocatedType`),
  and a type argument substituted from the metadata is translated back once more,
  so a rule pairing these JVM methods right turned missed overrides into false `final override`s (#355),
  like of `fun more(e: p.lib.sub.Event)` next to `override fun more(e: p.lib.Event)` of a Java `more(p.lib.Event)` —
  the matching has to change together with it.

- A relocation sweep merging packages, like `p/lib/` and `p/ext/` into `s/lib/`, must move apart the classes of the same simple name,
  like `p/lib/Event` to `p/lib/zz/Event`: the relocating tool writes both to one `s/lib/Event.class` otherwise, silently,
  and the listings of such a layout look like regressions of any rule telling merged packages (#415).
  A rule telling a package class by class where it would locate a class at the JVM name another class is paired with
  (`p/ext/Event` at `m/Event` of `p/lib/Event`, layout L18) regressed in every review round, as it acts on the pairing itself:
  of swapped packages, of overloads of one shape, of a shrunk member next to a JVM method of no member — it was dropped.

- An optimizer, like ProGuard (`method/marking/static`), makes the JVM method of a member static, keeping its descriptor and the metadata,
  so a static method of a class is not necessarily a JVM-only one, like of a `@JvmStatic` function (#355).

- A class file relocated twice keeps the metadata name of the first relocation, like `o/ext/Event` found as `s/p/ext/Event`,
  while the classes compiled against it refer to it as `p/ext/Event`, so the name a Kotlin class tells is not always the one its users know (#355).

- With the parameter classes missing, a class relocated alone into a subpackage of its relocated package (`p/lib/Event` to `s/lib/ev/Event`)
  cannot be told from a JVM method of no member naming a class of that subpackage next to a shrunk override (`je(Ls/lib/sub/Event;)V`, added by a bytecode tool):
  the class files are the same up to the names, see `apartCandidates` —
  taking a Kotlin class found by the package-given name, but telling a name of a relocation before, for the class itself fixes the latter
  and breaks package merges of the review harness (#355).

- Pairing more JVM methods of a relocated class right is not a gain by itself: a package the JVM methods leave untold, as relocated to two packages,
  keeps the lookups of packages merged into one, like `p/lib/` and `p/ext/` into `m/`, from false matches —
  counting the prefix of a supertype for the prefix pairing (`prefixRelocatedPairs`), or telling a package by its other classes the JVM methods name,
  fixed a few thousand listings of the #355 harness and broke a thousand of the merge layouts (#380), so measure such a rule on every layout —
  even the static methods of `@JvmStatic` functions paired with the signatures of their own companion object, not of the class,
  turned the listings of a layout left half-told wrong (#401).
  Telling a package which was left untold places there also the classes of it no JVM method pairs, like a shrunk member's,
  which turns into a false `override` — see `pairedPackages`.

- A sweep judging an extension "callable only with `Nothing`" from a fixed list of type arguments misjudges it since `Nothing` does not count (#366, #362):
  most such rows compile with a declared self-referring type — probe them with declared types too, see `isDeclarableFor`,
  also of a suspend function type: `interface X : suspend () -> X` makes `<T : suspend () -> T> Inv<T>` callable on `G<X>` of `G<V> : Inv<suspend () -> V>` (#376).

- A pool of declared types judging such rows needs their nullable forms too, and in every position of a class of several type parameters:
  `C01<K, V : K> : Box<K>` with `fun <T : List<T>?> Box<T?>.f()` compiles only as `C01<SL1?, SL1>` (`interface SL1 : List<SL1>`),
  and 36 rows of the #334 sweep judged callable only with `Nothing` compile with such types, or a self-referring `interface Y : A29<Y>, Comparable<Y>` (#386).

- A pool judging rows "callable only with `Nothing`" needs the types nesting `Nothing` which mirror a pin of the class's own supertypes (#427):
  `<T> W2<MutableList<out T>, Sink<T>>` on `W2<MutableList<Nothing>, V>` compiles with `V = Sink<Nothing>`, which counts,
  as the `Nothing` is fixed by the supertype, and over 300 rows of the #403 review's sweeps judged so compile with such types —
  but not where only the reader's choice of `V` puts the `Nothing` in, like `K2<List<Nothing>>` of `K2<V : List<Int>> : Pr<V>`
  for `<T : CharSequence> Pr<List<T>>`, which does not count, see `hasOnlyTypesNestingNothing` (#435).

- A class whose constructors are all `internal` is still extended from another module, through a public open subclass of its own module, see `isOnlyDeclaredOtherThan` (#386).

- A probe declaring a type of both `CharSequence` and a `Collection`, like `interface Y : L, Set<Y>, CharSequence`, fails with `must override 'isEmpty'`,
  as `isEmpty()` is a member of both — declare it, `{ override fun isEmpty(): Boolean }`, or the sweep judges the row as rejected (#411).

- kotlinc running out of memory on a large probe file, like 39000 lines, prints `exception: java.lang.OutOfMemoryError` and no `error:` line,
  so a judge taking the probes with no error as compiling takes all of them — keep the batches to a few thousand probes, and stop on `exception:`.

- Kotlin never passes named arguments to a Java method of its own, even one compiled with `-parameters`, so a Java method taking parameters never shadows an extension — see `isShadowingJavaMethod`;
  a Java method overriding a Kotlin member, or merged with one, takes the names of the Kotlin one though, like `k.over(x = 1)`, see the entry on `namedByKotlinMembers` below —
  its shadowing is not modelled: the extension next to such a Java override stays listed.

- kotlinc 2.4.21 and 2.5.0 infer the `T` of an invariant `X<T>` from an `out Nothing` projection, also nested in an invariant position,
  like `fun <T> Inv<MutableCollection<T>>.f()` on `Inv<MutableCollection<out Nothing>>`, but not from `out String`, nor does it accept `Inv<MutableCollection<String>>` there —
  as `Nothing` does not count as a type argument making an extension callable (#366), the `out` of `java.util.List<out V>` is kept, see `projectionsOf`.

- A JDK interface named in Kotlin, like `java.util.Collection<String>`, is no supertype of another one named so, like `java.util.List<String>`:
  the Java supertypes of `java.util.List` are mapped to the built-in types, like `MutableCollection<E!>`, so only those are reached.

- In a sweep of classes of two type parameters, like `interface R<K, V : K> : Pair<K, V>`, the type arguments have to be combined per extension,
  like `R<W<X>, X>` of `interface X : W<X>` for `fun <T> Pair<W<T>, T>.f()` — a fixed pool of pairs judges such rows as rejected, which kotlinc accepts.
  A row callable only with `Nothing`, or `Nothing?`, as a type argument of the class counts as rejected (#366),
  but a pool lacking a self-referring type, like `X`, also judges so the rows which only such a declared type makes callable.

- kotlinc does not convert an anonymous function to a suspend function type:
  `k.f(fun(): String = "")` calls the extension taking `() -> String` next to a member taking `suspend () -> CharSequence`,
  which a lambda, a callable reference, and a value of the function type call —
  so probe a parameter of a function type with an anonymous function too, see `acceptsTypeArguments`.

- A lambda, or a function reference, is typed against the type of the parameter of each candidate,
  so a member accepting every value of the type of an extension's parameter may still not take them,
  and kotlinc calls the extension — see `isConvertedTo`, `functionSupertypeOf`.
  Probe a parameter of a function type, or of a functional interface, also with lambdas with and without explicit parameters,
  anonymous functions, with and without a receiver, references to functions of another return type, with a default parameter,
  and suspend ones, and a generic class also on projected and function-typed receivers.

- kotlinc's warning `this extension is shadowed by a member` tells no verdict: it is reported for `fun B.on(f: suspend () -> Unit)`
  next to `fun on(f: Function<Unit>)`, though `b.on(::returningString)` of a suspend function calls the extension — probe the calls (#376).

- A member / extension pair is told as never reaching the extension only as far as its probes go:
  `fun f(x: Comparable<String>)` next to `fun <T : CharSequence> S.f(x: Comparable<T>)` calls the member for a `Comparable<String>`
  and a `Comparable<CharSequence>`, but the extension for a `Comparable<StringBuilder>` —
  probe a type parameter of the extension with an unrelated type satisfying its bounds, and a generic receiver also with `Nothing`.

- K2 judges the override of a Java method by the first path to a generic Kotlin supertype, not by the nearest one, see `typeArgumentGivers`.

- A Java `put(int)` never implements a Kotlin `put(t: T)` given `Integer` by a Java class, whatever its nullability, see `javaGivenPositions` —
  the listing does not follow it for a `@NullMarked` class yet.

- A Java method overriding a Kotlin member, or merged with one, takes its parameter names for kotlinc, so `put(t = 1)` compiles,
  while a named-argument probe of a member merged only of Java methods fails, see `namedByKotlinMembers` —
  a merge dropping the only Kotlin row for an `arg0` one is a regression a sweep must probe by a named call.

- The `inheritedCandidates` rules deciding which merged member is listed are not transitive:
  a rule overriding the rank order let three members beat each other in a circle, and `resolve` returned `null` —
  keep the guard of `listed`, and sweep three-way joins.

- A Java `put(Integer)` overriding a member given `@NotNull Integer` along one path and `@Nullable Integer` along another takes a platform type,
  while the member itself, not overridden, takes the type of its first path, see `isJavaTypeArgument`, `givenPositions`.

- A type argument annotated nullable given through a generic Java class passing its type variable on,
  like `JMid<@Nullable Integer>` of `JMid<T> extends GenericPut<T>`, also one marked by `@NullMarked`, or a Kotlin `KN : JMid<Int?>`,
  still disagrees with a `@NotNull Integer` of another path, so that the Java override takes a platform type —
  a walk of the givers stopping at the Java class misses it, see `typeArgumentGivers`.

- The Gradle test build rejects `abstract class X : J(), JDb` (`J implements GenericPut<Integer>`, `JDb` a default `put(Integer)`) with `must override 'put' because it inherits multiple interface methods`,
  while kotlinc compiles it against the compiled Java classes, so it is no fixture.

- A member deprecated as `HIDDEN` compiles to a synthetic JVM method with no generic signature,
  so its `genericParameterTypes` are erased, like `Object` for a `put(t: T)` — tell its type parameters by the Kotlin metadata, see `typeVariableParameterOf`.

- A Kotlin class joining a member given `Integer` by Java (`Int!`) with one given `Int` by Kotlin, like `Y : JavaBase(), GenericPut<Int>`,
  has one member typed like the one of the more specific return type, or else declared first,
  which a Java `put(Integer)` below overrides when it takes `Int!` — but only when no Java class above declares the method itself,
  like a `put(Integer)` of `JavaBase`, which keeps the one given `Int` a member apart, see `isJoinPickedOver`,
  while a Java interface declaring it does not.

- Probe the setter of a synthetic property by an assignment, from outside the class, and from a subclass:
  `'val' cannot be reassigned` tells a setter not taken, `cannot access` one taken, but not visible —
  and which of two setters of the type is taken only their visibility tells, see `settersInDeclarationOrder`.

- When probing whether a generic function overrides, compile it both with the `override` modifier and without:
  one rejected with the modifier (`overrides nothing`) might be rejected without it too, as an `accidental override` of the same JVM signature,
  while an overload of the same JVM signature might compile, like `where T : Comparable<T>, T : Any` next to `<T : Comparable<T>>`, see `boundsMatch`.

- A synthetic property assignment compiling from another module does not tell which setter it calls:
  kotlinc 2.4.21 and 2.5.0 call an internal setter of a generic Kotlin class there in some shapes, like `X.setP$module` for `x.p = 1`, see `isCalledAnyway` —
  #372 took it for the public setter of a Java superclass, so read the bytecode (`javap -c`) of a probe telling a setter.
  Whether it does depends on the class of the getter, not on the type the setter takes.

- An assignment from a subclass in another module, like `class S : L0<Int>() { fun f() { p = 1 } }`, of a property kotlinc sets by the internal `setP` of a generic class,
  passes the frontend and crashes the JVM backend (`No override for FUN IR_EXTERNAL_DECLARATION_STUB name:setP visibility:internal`, also in 2.5.0) with no `error:` line —
  a batch of such probes dies whole, so judge by the assignment from outside, and keep subclass probes in batches of their own.

- A synthetic property sweep row judged on a receiver like `X<String>` of a generic class, where a `setValue(String)` sets a `T getValue()`,
  is an artifact of the receiver: the hint of the class listing stays `val` for the type parameter (#372), see `settersInDeclarationOrder` —
  and javac rejects a private `setValue(T)` next to a public one of the same substituted signature (`weaker access privileges`),
  so no fixture shows the private setter of a generic class passed over in a listing of the type parameter.

- Read every error of a probe, not only the first one, and not only the type a mistyped `val x: Marker = …` names:
  `val r: Marker = Thread::name` reports the type `KMutableProperty1<Thread, String!>`, and, on the reference itself,
  `the feature "references to synthetic java properties" is unsupported`.

- kotlinc merges the members the direct supertypes contribute around the first one, so their order tells the listing:
  `X : JImpl<String>(), Function<String, String>, K` (`K` an `apply(x: String?)`) has one `apply`, as the `String!` of `JImpl` is merged with both,
  while `X : Function<String, String>, K, JImpl<String>()` has two, as K2 enhances the JDK method to take `String` —
  and a Kotlin class joining some of them below contributes every member it keeps apart, each by the one it picks,
  a merged member as one only next to the members of its own supertypes — another Kotlin member of the same signature named below the join parts it again —
  while a Java class joining them from different supertypes merges them all.
  `inheritedCandidates` groups the candidates of all the supertypes at once, one per class, telling the joins below only in narrow cases
  (`contributionOrder`, `mergedThroughClasses`): broader rules (grouping by the joining classes, types of JDK interfaces merged by their nullability)
  regressed neighbouring shapes in #339.
  A sweep of joins needs every order of the supertypes, the joins named through Kotlin and Java classes next to other supertypes,
  Kotlin classes one to three levels below the joins, and members with bodies: each of these regressed on its own.

- When probing kotlinc, `val r: Marker = x::apply` names the type of one overload, with no ambiguity, when the class has two,
  the message of an empty concrete subclass tells one abstract member from several (`member:` / `members:`), but not which —
  an override of only one of them does,
  and an `override fun <T> toArray(g: IntFunction<Array<T>>)` compiles also on a class where `x.toArray(g)` does not resolve,
  as Kotlin hides the member of `java.util.Collection` only from calls.

- `reflectedValue` swallows what a conversion of a reflected member throws, dropping the whole member silently,
  like every Java method overriding a Kotlin member taking a mutable collection was, see `reflectedClassName` —
  a member missing from a listing may be a conversion failing, not a rule of the listing.

- `Class.getDeclaredMethods` returns the methods of the same name in an order which differs with what the JVM loaded before,
  even with the path of the class directory, so a rule taking the first method of a name and parameter types,
  like the abstract `getP()String` of a hidden `val p` declared abstract again next to its bridge `getP()Object`,
  made listings depend on what was listed before, and differ between runs of the same order (#454) — see `methodOfParameters`.
  Still compare two builds in the same listing order, and list a row right on one and wrong on the other alone before counting it as a regression.

- A test of a class which cannot be loaded while all its supertypes are on the classpath makes its class file too new (`tooNew`),
  as leaving a supertype out ends `mustImplementNotes` before the metadata rules of a class which cannot be loaded run, see `introspectorWithUnloadableClassesTooNew`.
  Those rules tell some shapes the JVM methods of a loaded class do not, like collapsed overloads below a class re-abstracting one of them:
  telling a class which cannot be loaded by the JVM methods of its class files instead, like a loaded one, regressed hundreds of rows of the #390 sweeps (#454).

- kotlinc compiling many probe files in one run reports the errors of the backend, like `inherited platform declarations clash`,
  only when no file of the run has an error of the frontend —
  compile the files which passed again, without the failing ones, until none of them fails.

- A call missing an argument names the parameter of the member kotlinc picks, like the `p0` of a Java method,
  while a named call still takes the name of a Kotlin member merged with it, like `m13(a = arrayOf(""))` —
  so the message does not tell which names a call may use, probe the named call itself.

- Overriding a member in a subclass of a class of two members of the same JVM signature, like `apply(x: String): String` next to `apply(x: String?): String?` below a join of a Java `apply(T)`,
  fails with `accidental override` whichever member it targets, when its return type makes the JVM signature of the other one —
  such a probe tells nothing of the members, unlike `overrides nothing` or `does not implement`.

- An empty concrete subclass of a class joining a hidden member may fail with `inherited platform declarations clash`, not `does not implement`,
  though the joining class itself compiles — such a probe tells nothing of the abstract members, probe them by calls.

- kotlinc's `named argument is prohibited for parameter with an ambiguous name` also counts names no listing shows:
  of hidden and internal members, and of the members a joined override renames — but not along a single path, see `ambiguousNamePositions`.

- A call naming no parameter of the member, like `x.apply(arg0 = "")`, makes kotlinc list every member of the name as a candidate
  (`none of the following candidates is applicable: fun apply(p0: String?): String … fun apply(x: String): CharSequence …`),
  or name the parameter of the single one (`no value passed for parameter 'p0'`) — the probe telling how many members a class has,
  where the null call, the return type and the empty concrete subclass cannot, like below a join of a half-nullable JDK interface (#374).

- The sweep model counting the members rendered without a modifier as abstract can be right by accident:
  a visible member rendered abstract in place of the hidden one kotlinc demands — confirm a changed abstract count
  by overriding each candidate signature in a concrete subclass of its own.

- A `var` of a Kotlin interface which a Java class joins with a getter of its Java superclass alone, or with accessors of two modalities,
  makes every Kotlin subclass fail with `inherited platform declarations clash`, so such a shape is no fixture —
  and so does a Kotlin class joining a Java getter with an abstract interface property itself, so only interface defaults make Kotlin-join fixtures.

- kotlinc 2.4.21 and 2.5.0 compile a concrete subclass, of another module, of a class with an internal abstract member when it declares a function of that signature without `override`,
  like `fun ia(): String = ""` — `override fun ia()` is rejected (`has no access … so it cannot override it`), and leaving it out too (`inherits invisible abstract member`),
  though the JVM method `ia$pmod()`, of the mangled name, stays abstract: a call through the base type fails with
  `AbstractMethodError: … does not define or inherit an implementation of … ia$pmod()`.

- Overloads of an interface collapsing once given a type argument, like `h(t: T)` given `List<String>` next to a default `h(t: List<String>)`,
  are merged by kotlinc only at a class joining another supertype of that signature, see `isImplementedByMergedDefault` —
  probe such overloads with and without a sibling supertype.

- The class-file path of `bridgeSignatures` cannot be told from its reflection fallback by a test, like one of a class file too new for ASM:
  the bridges are read only for a reflected `Method`, so the declared methods of the class reflect, telling the same bridges,
  while a Java class whose methods do not reflect, like of a parameter class missing, is not described by kotlin-reflect either,
  its member listed from the built-in type instead (#370).

- When probing kotlinc with Kotlin sources compiled in two runs into one output directory, like a library and its subclasses after javac,
  give the runs different `-module-name`s: the second `META-INF/main.kotlin_module` overwrites the first one,
  so that its top-level functions are `unresolved reference`s.

- A named call passes an array to a vararg without a spread, like `go(a = arrayOf(""))` of `fun go(vararg a: String)`, unlike a positional one —
  so a sweep judging a listed vararg by a named array call must count it as accepted.
  A reference `val r: Marker = x::go` names a Java array of platform elements as `Array<(out) String!>`, telling it apart from the elements of a Kotlin member merged with it (#388).

- `arrayOf("")` and `mutableListOf(1)` infer their element type from the parameter, so `go(arrayOf(""))` compiles on an `Array<String?>` member too —
  only a value of a declared type, `val v: Array<String> = arrayOf(""); x.go(v)`, tells `Array<String>` from `Array<String?>`,
  or the `(out)` of a Java `@Nullable String[]`, an `Array<(out) String?>`, from an invariant `Array<String?>` (#388).

- The `operator` of a merged member depends on the specificity of the return types of the members merged, see `contributedOperator` —
  sweep operator merges also with returns differing in nullability, Java boxed and platform returns, and generic members given by Java.
  A renaming override of a generic class prohibits named arguments also along a single path, see `ambiguousNamePositions`.

- A listing driver splitting a classpath ending in `:` into the URLs of a `URLClassLoader` gives it `File("")`, the current directory,
  which `classpathRoots` takes as a root (it drops only the empty entries of `java.class.path`), so the extension index scans every class file below it —
  run such a driver from an empty directory, and check that an extension name pattern of the driver matches the sweep's names,
  as a sweep listed by no row reads as every callable extension missed (#419).

- Java reflection erases the `W?` and `W & Any` a Kotlin class gives its superclass, like `L0<W> : D<W?>()`, to the bare `TypeVariable` of `genericSuperclass`,
  so a walk telling whether a type argument reaches a Kotlin class as a platform type has to read the supertypes of the `KmClass` — see `givenPlainPlatformType` (#433).

- An infix call goes through a property whose type has an `infix operator fun invoke`, like `Foo plus 1` of `val plus: Task`,
  while an operator call, like `Foo + 1`, never goes through a property — so probe a property next to an infix operator extension by both forms (#378).

- kotlinc resolves an overload by the lower bound of a flexible type:
  `go(arrayOf(""))` picks the `Array<(out) String>!` of a Java `String @NotNull []` over a Kotlin `Array<String>?`,
  though the widest rendering of the former, `Array<out String?>`, listed since #431, is no subtype of the latter.
  So a sweep judge resolving the listed types as Kotlin types predicts ambiguities kotlinc does not report; count such rows apart.

- A value of a declared read-only type does not tell what a Java collection parameter takes:
  kotlinc rejects a mutable collection of a subtype of the element, or of an array of other elements (`Java type mismatch … Use explicit cast`),
  like a `MutableList<Int>` for a `List<Object>`, or a `MutableList<Array<String>>` for a `List<@Nullable String[]>` —
  but only for the collection at the top of the parameter type of a Java method's own signature:
  one nested in an `Iterable`, a Java array, a vararg, or under `? extends`, takes the subtypes,
  like a `MutableIterable<MutableList<Array<Int>>>` for an `Iterable<List<Object[]>>`,
  and so does a Kotlin member given the type by Java, like a `MutableList<Array<Int>>` for `put(x: List<T>)` given `Object[]`.
  Probe mutable values too, of every nesting, see `renderedParameterType`.

- kotlin-reflect's `isSubtypeOf` does not tell the `(out)` of a Java array:
  `Array<out String!>` is no subtype of the `Array<(out) String!>!` of a `String[]`, while `Array<out Any!>` is one of the `Array<(out) Any!>!` of an `Object[]`.
  Tell a Java array by the Java types, see `markJavaPlatformTypes`.

- kotlinc takes a Kotlin class file found by another name than its metadata name as a class of its own, with its members:
  a Java `JMid extends s3.X`, `s3/X` a copy of `lib/X` relocated alone, makes an `open fun third()` of `Owner : JMid, lib.X`
  fail with `'third' hides member of supertype 'X'` when only the copy declares `third()` —
  so copies of one metadata class reached through a Java supertype are not one class to kotlinc, nor to the JVM, see `javaNamedCopy` (#421).
  kotlinc looks the supertypes of such a copy up by their metadata names, never by the names its class file gives them,
  but the same class files are also a library shaded whole, which kotlinc, seeing it not relocated, takes for the original:
  a copy is walked apart only where the original and the supertypes of the copy are found by their metadata names, and nothing names them relocated,
  see `apartCopies` — telling them apart past that, by the class file of the copy or by the relocation of the owner,
  took a copy's own `s3/Y`, or a decoy at `sh/lib/Y`, where kotlinc reports `cannot access 'lib.Y'` (#447).

## Anti-patterns to avoid

- Do not add content to this file that is already discoverable by reading the source or build scripts — that inflates context without adding signal, reducing AI agent task success rates (see [arxiv 2602.11988](https://arxiv.org/abs/2602.11988)).

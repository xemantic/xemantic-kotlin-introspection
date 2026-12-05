# xemantic-kotlin-introspection

Kotlin API introspection of the classpath, rendering LLM-friendly signatures

[<img alt="Maven Central Version" src="https://img.shields.io/maven-central/v/com.xemantic.kotlin/xemantic-kotlin-introspection">](https://central.sonatype.com/artifact/com.xemantic.kotlin/xemantic-kotlin-introspection)
[<img alt="GitHub Release Date" src="https://img.shields.io/github/release-date/xemantic/xemantic-kotlin-introspection">](https://github.com/xemantic/xemantic-kotlin-introspection/releases)
[<img alt="license" src="https://img.shields.io/github/license/xemantic/xemantic-kotlin-introspection?color=blue">](https://github.com/xemantic/xemantic-kotlin-introspection/blob/main/LICENSE)

[<img alt="GitHub Actions Workflow Status" src="https://img.shields.io/github/actions/workflow/status/xemantic/xemantic-kotlin-introspection/build-main.yml">](https://github.com/xemantic/xemantic-kotlin-introspection/actions/workflows/build-main.yml)
[<img alt="GitHub branch check runs" src="https://img.shields.io/github/check-runs/xemantic/xemantic-kotlin-introspection/main">](https://github.com/xemantic/xemantic-kotlin-introspection/actions/workflows/build-main.yml)
[<img alt="GitHub commits since latest release" src="https://img.shields.io/github/commits-since/xemantic/xemantic-kotlin-introspection/latest">](https://github.com/xemantic/xemantic-kotlin-introspection/commits/main/)
[<img alt="GitHub last commit" src="https://img.shields.io/github/last-commit/xemantic/xemantic-kotlin-introspection">](https://github.com/xemantic/xemantic-kotlin-introspection/commits/main/)

[<img alt="GitHub contributors" src="https://img.shields.io/github/contributors/xemantic/xemantic-kotlin-introspection">](https://github.com/xemantic/xemantic-kotlin-introspection/graphs/contributors)
[<img alt="GitHub commit activity" src="https://img.shields.io/github/commit-activity/t/xemantic/xemantic-kotlin-introspection">](https://github.com/xemantic/xemantic-kotlin-introspection/commits/main/)
[<img alt="GitHub code size in bytes" src="https://img.shields.io/github/languages/code-size/xemantic/xemantic-kotlin-introspection">]()
[<img alt="GitHub Created At" src="https://img.shields.io/github/created-at/xemantic/xemantic-kotlin-introspection">](https://github.com/xemantic/xemantic-kotlin-introspection/commits)
[<img alt="kotlin version" src="https://img.shields.io/badge/dynamic/toml?url=https%3A%2F%2Fraw.githubusercontent.com%2Fxemantic%2Fxemantic-kotlin-introspection%2Fmain%2Fgradle%2Flibs.versions.toml&query=versions.kotlin&label=kotlin">](https://kotlinlang.org/docs/releases.html)
[<img alt="discord users online" src="https://img.shields.io/discord/811561179280965673">](https://discord.gg/vQktqqN2Vn)
[![Bluesky](https://img.shields.io/badge/Bluesky-0285FF?logo=bluesky&logoColor=fff)](https://bsky.app/profile/xemantic.com)

## Why?

LLM agents can act by writing code, e.g. Kotlin scripts executed with [xemantic-kotlin-script](https://github.com/xemantic/xemantic-kotlin-script).
But the APIs available to the agent are not always in its training data,
or might have changed since,
so the agent needs to look them up, the way a developer would in the IDE.

This library resolves any Kotlin declaration available on the classpath,
and renders it as a Kotlin signature, without the bodies,
together with the extensions of the type, which are defined anywhere on the classpath.
It can also search the declarations, when the exact name is unknown.
The output is paged, so it fits into the context window of the LLM.

Extracted from [Golem XIV](https://github.com/xemantic/golem-xiv).

## Usage

In `build.gradle.kts` add:

```kotlin
dependencies {
    implementation("com.xemantic.kotlin:xemantic-kotlin-introspection:0.1.0")
}
```

Then:

```kotlin
val introspector = KotlinIntrospector()
println(introspector.resolve("com.example.TestClass"))
```

prints:

```kotlin
// com.example.TestClass [page 1/1]
class TestClass(val name: String) {
    fun greet(): String
}
// from com.example
fun TestClass.farewell(): String
// from com.example.ext
val TestClass.uppercaseName: String
fun TestClass.describe(): String
```

while `introspector.search("TestClass")` lists the fully qualified names of the matching declarations:

```kotlin
// search results for "TestClass" [page 1/2]
com.example.AbstractTestClass
com.example.AnnotationTestClass
...
```

* Both `resolve` and `search` take the 1-based `page`, and the positive `pageSize`, `10` by default,
  and return `null` if nothing is found.
* The output is paged by items,
  and every page can be read on its own,
  as the headers the items are listed under, like the `// from` header of the extensions,
  are repeated on every page.
* A class is paged by its enum entries, its members, and its extensions, one item each.
  A member is never split across pages,
  so a multi-line block, like a `companion object { … }`, counts as a single item,
  and the `pageSize` does not bound the number of lines of a page.
  A companion object having more members than a page comes with a hint to page through it by resolving it directly,
  like `introspector.resolve("com.example.Outer.Companion")`.
* A member is resolved by the name of its class, like `com.example.Outer.create`,
  which finds everything of that name the listing of the class shows:
  its members, the members of its companion object, and the extensions of the class and its supertypes,
  paged by signatures, one item each.
  An entry of an enum class is resolved by its name too, like `com.example.Color.RED`, rendered as a bare `RED` line,
  following its own deprecation, if any, like in the listing of the enum class, like `@Deprecated("Use CRIMSON") RED`,
  while an entry deprecated with the `HIDDEN` level, which Kotlin does not resolve, is not resolved,
  only listed with its deprecation, as a `when` expression still has to cover it,
  and so are the members the compiler generates for every enum class, which its listing implies, and does not show,
  following a comment telling they are called on the name of the class, which their signatures do not tell:
  `/* called as Color.entries */ val entries: EnumEntries<Color>`, also of an enum class compiled before Kotlin 1.9, for which Kotlin resolves it too,
  `/* called as Color.valueOf(…) */ fun valueOf(value: String): Color`, and `/* called as Color.values() */ fun values(): Array<Color>`,
  followed by the members of the same name of its companion object, if any, also the inherited ones,
  a member of the same signature following a comment telling it is called only on the companion object,
  like `/* called as Color.Companion.valueOf(…) */ fun valueOf(value: String): Int`, also one taking context parameters,
  as Kotlin calls the generated one for `Color.valueOf("RED")`,
  and so is an extension of these names on a supertype of the companion object, like `/* called as Color.Companion.values() */ fun Parser.values(): Int`.
  The extensions of its companion object, like `fun Foo.Companion.parse()`, called as `Foo.parse()`,
  are listed, and resolved, with the extensions of the class, like `String.Companion.format()` with `String.format()`,
  unless the companion object is deprecated as hidden, like by an upgrade of its library after compiling the extension,
  as Kotlin no longer calls `Foo.parse()` then,
  but not the extensions on the supertypes of the companion object, also called as `Foo.parse()`,
  not to flood the listing of the class, like with the ones on `Any`,
  which are still resolved by the name of the class, like `com.example.Foo.parse` of `fun Parser.parse()` for `companion object : Parser`,
  following a comment telling how they are called, as their receivers do not tell it,
  like `/* called as Foo.parse() */ fun Parser.parse(): Foo`, or `/* called as Foo.parse(…) */` of one taking parameters,
  or `/* called as Foo.parse(x = …) */`, naming the arguments, next to a member of other parameter names,
  like `fun parse(other: Int)`, called for `Foo.parse(1)`,
  or `/* called as Foo merge … */` of an infix one called only so,
  as a member of the companion object which is not infix is called for `Foo.merge(…)`,
  and `/* called as Foo + … */`, `Foo[…]`, `… in Foo`, `-Foo`, `Foo(…)`, or `val x by Foo` of `getValue`, of an operator called only so,
  or `Foo.Companion(…)`, of the name of the companion object, of an `invoke` next to a public constructor taking the call `Foo(…)`,
  like `class Foo(x: Int)`, also of a functional interface converted from its function type,
  like `class Foo(x: Runnable)` next to `operator fun Bar.invoke(x: () -> Unit)`,
  as a member which is no operator is called for `Foo.plus(…)`, also the synthetic property of a Java getter returning a Kotlin type with an `operator fun invoke` taking the arguments, like `getPlus()`,
  an infix operator by the form which reaches it, like `/* called as Foo plus … */` next to a member which is an operator, but not infix,
  while an operator called by a statement is told by the statement, as written, like `/* called as for (x in Foo) */` of `iterator`,
  `/* called as val (a) = Foo */` of `component1`, or `/* called as val (_, b) = Foo */` of `component2`,
  the variable named by the index past `z`, like `c27` of `component27`,
  which compiles only when the companion object has the operators of the components skipped too,
  and an operator of no such form, like `inc`, a `component2` without an operator `component1`,
  or an `iterator` returning a type whose `hasNext()`, or `next()`, is no operator,
  unless an operator extension of its name on the type is on the classpath, which kotlinc calls instead,
  is neither listed, nor resolved, when a member of the companion object is called instead for `Foo.inc()`, or `Foo.component2()`,
  nor is one which members called instead take in both forms, like `operator fun plus(x: Number)` with `infix fun plus(x: Int)`,
  unless the class extends the supertype too, so that they are also called on its instance, like `foo.parse()`,
  where no member of the class, like `fun parse()`, is called instead,
  except the ones of the standard library, like for the supertypes of the class,
  while the ones of a protected companion object, called so only within the subclasses,
  follow the line `// protected: from subclasses only`,
  as kotlinc 2.4.21 and 2.5.0 compile `Foo.parse()` anywhere, failing elsewhere with an `IllegalAccessError`,
  while the ones of a companion object within a protected class are told by the comment of the protected class,
  like its members,
  and neither the extensions on the companion object, nor the ones on its supertypes,
  shadowed by a member of the companion object, which Kotlin always calls instead, are listed or resolved,
  like `fun shadow()` for `fun Parser.shadow()`, while `fun shadow(x: Int)` does not shadow `fun Parser.shadow(y: Int)`,
  called as `Foo.shadow(y = 1)`, see the shadowed extensions below,
  while the members which the companion object inherits, but from `Any`, are resolved by the name of the class too,
  like `com.example.Foo.parse` of `fun parse()` of `companion object : Parser()`, within its declaration,
  under the `// inherited from …` header of the supertype,
  also the getter, and the setter, of a Java supertype read as a synthetic property, like `getTitle()` of `Foo.title`,
  while a class nested in the companion object is resolved only through it, like `com.example.Foo.Companion.Builder`,
  as Kotlin does not resolve `Foo.Builder` either.
  The deprecation of a companion object deprecated with the `WARNING` or the `ERROR` level,
  which Kotlin reports for `Foo.parse()`, and `Foo.Companion.parse()`,
  is told on its extensions listed with the class, or resolved by the name of the class, like `com.example.Foo.parse`,
  also on the ones on its supertypes resolved so,
  in a comment, as no annotation compiles there,
  after the deprecation of the extension itself, if any,
  like `/* companion object deprecated: "Use the constructor", level = DeprecationLevel.ERROR */ fun Foo.Companion.parse(): Foo`,
  qualified when the class extends the supertype too, as Kotlin reports nothing for `foo.parse()` called on its instance,
  like `/* companion object deprecated: "Use the constructor" (when called on the class name) */ fun Parser.parse(): Foo`.
  Such an extension, called both ways, tells the deprecation of the class itself the same way,
  like `/* class Foo deprecated: "Use Bar" (when called on the class name) */ fun Parser.parse(): Foo`,
  rather than by the comment before the page, see below.
  The deprecation of the class itself, which Kotlin reports for `Foo.parse()` too, on the name of the class the caller writes,
  is told by the header of the class when the class itself is resolved,
  and by a comment on every page of whatever is resolved by a name going through it,
  like the members and the extensions of its companion object, or its nested classes,
  one for each deprecated class the name goes through, the outermost first,
  like `// in @Deprecated("Use Bar", level = DeprecationLevel.ERROR) class Foo` for `com.example.Foo.Nested.create`,
  also for a companion object resolved by its own name, like `com.example.Foo.Companion.parse`,
  or an object, also of its extensions, like `Obj.ext()`, or of an enum class, like `Color.RED.ext()`,
  also of its entries, and its generated members, like `Color.RED`, or `Color.valueOf("RED")`,
  as Kotlin reports each of them, like for `Foo.Nested.create()`,
  merged with the comment telling a protected class, like `// in @Deprecated("Use Bar") protected class Outer.Foo`,
  but, of a member resolved by its name, not on a page with only the members, and the extensions, of the class called on its instance,
  like `foo.bar()`, or `foo.ext()`, where Kotlin reports nothing, unlike a nested class resolved itself, which tells it on every page,
  and not for the classes enclosing the class a typealias expands to, like `Foo` for `Alias.create` of `typealias Alias = Foo.Nested`,
  whose names the caller never writes.
  The comment of a nested class marks its uses by the qualified name, like its constructor, or its companion object,
  as Kotlin reports nothing for the nested class used only as a type, like `val nested: Foo.Nested`.
  A class deprecated as hidden is not resolved, and neither is anything within it.
  The members a class inherits from its supertypes, without redeclaring them, are not listed, not to bloat the listing,
  but they are resolved by its name, after the members it declares, which override them, and before the extensions,
  each as declared by the nearest supertype declaring it, under its `// inherited from` header,
  with the type arguments the class gives for the type parameters of the supertype substituted,
  like `kotlin.collections.MutableList.get`, rendered as `operator fun get(index: Int): E` of `kotlin.collections.List`,
  or the `get` of a class extending `java.util.AbstractList<String>`, rendered as `operator fun get(index: Int): String`,
  while a type parameter of the member named like a type parameter of the class it refers to is renamed apart from it,
  like `fun <U1> thenApply(arg0: Function<in U, out U1>?)` for a class extending `java.util.concurrent.CompletableFuture<U>`.
  An override wins over the member it overrides, while the overloads it does not override are inherited too,
  and of the members of the same signature of unrelated supertypes, the one of the most specific return type wins,
  like `MutableCollection.iterator(): MutableIterator<E>` over `List.iterator(): Iterator<E>` for `MutableList`,
  also of the types related only through a Java class, like `java.util.ArrayList`, a subtype of `MutableList`.
  A member with a body of an interface is rendered as `open`, also when inherited by a final class,
  telling it apart from an abstract one.
  The methods which a Java supertype declares are inherited too, as kotlin-reflect describes them,
  like `fun ensureCapacity(arg0: Int)` of `java.util.ArrayList`,
  or converted from the Java reflection alike, when kotlin-reflect cannot describe them,
  like the `addFirst` of `java.util.LinkedHashSet` since JDK 21,
  or describes a built-in type instead, like `set(E)` of `java.util.ListIterator` named as a supertype,
  but the ones overriding a member of a Kotlin supertype, like the `get` of `java.util.ArrayList`,
  for which the Kotlin member is inherited instead, declared with the names of its parameters, which the JDK does not tell,
  unless the Java method makes it more visible, like the public `clone()` of the protected one of `kotlin.Cloneable`,
  or returns a more specific type,
  or takes types the Kotlin member does not, like the platform types of the `put` of `java.util.Hashtable`,
  which, as no pure implementation of `MutableMap`, lets `put(null, …)` compile —
  the `// inherited from` header names the declaration whose types are rendered,
  so `java.util.Hashtable` for its `put`, but `kotlin.collections.MutableMap` for the one of `java.util.TreeMap`, though the JDK class declares it too,
  as naming the JDK class everywhere would trade the parameter names, like `key` and `value`, for `arg0` and `arg1`,
  and the ones overriding a JDK method which the built-in type does not have, like the `sort(Comparator)` of `java.util.List`,
  as Kotlin calls the `MutableList<T>.sort(comparator)` extension instead.
  A member a Java supertype implements is rendered of the modality of the Java method,
  like `open` for an abstract class extending `java.util.ArrayList`,
  or `final` when implemented by a final Java method,
  or `abstract` when the Java class declares it abstract again,
  like `abstract fun hashCode(): Int` for a class extending `java.security.Permission`.
  A member of a Kotlin supertype which is not part of the API, like an internal class, public on the JVM,
  which a Java class extending it does not override, is inherited from that Java class,
  or from the nearest public subclass of it, when the Java class is package-private,
  or the nearest public interface extending it, when a package-private Java interface extends an internal one,
  or the public class implementing that one, rendered as within it,
  as `abstract`, when a concrete subclass has to implement it,
  like `abstract fun put(k: Int?): Int` next to the `open fun put(arg0: Int): Int` the Java class declares, a JVM method of its own,
  or else `open`, or final, like `fun h(): Int`,
  and so through a Kotlin class exposing such a supertype, which only a suppressed `EXPOSED_SUPER_CLASS` error allows,
  while resolved on that Kotlin class itself, it is listed as a member of its own, with no header,
  followed by a comment naming the class declaring it,
  like `abstract fun f(): Int // declared by internal com.example.InternalBase`,
  or `// declared by hidden …` of one deprecated as hidden,
  so that every header names a class the user code can name.
  Two members of the same signature as rendered, regardless of the names of their parameters,
  which the compiler keeps apart, as JVM methods of their own,
  like the `put(@NotNull Integer)` of a Java class next to the `put(key: Int)` of a Kotlin interface, `put(I)` on the JVM,
  are both listed, the Java one followed by a comment telling its JVM signature, by the simple names of its parameter types,
  like `open fun put(arg0: Int): String // put(Integer) on the JVM`,
  also a JVM-only member of a built-in type, like `putIfAbsent(Object, Object)` of `MutableMap`,
  and a Kotlin member standing for the method of a Java class implementing it, listed with its own names,
  which a call can name, like `open fun put(t: Int): String // put(Integer) on the JVM`,
  as is the method of a Java class merged with a Kotlin member, which takes the names of the latter,
  like `override fun apply(c: String?): String // apply(Object) on the JVM`, where `apply(c = null)` compiles.
  The members merged, of a Kotlin parameter named differently by some of them, like `put(t: T)` and `put(q: T)`,
  are listed as the one picked, of its names, followed by `// named arguments prohibited: ambiguous parameter names`,
  as kotlinc 2.4.21 and 2.5.0 let no call name the parameter, "named argument is prohibited for parameter with an ambiguous name",
  also a hidden member, an internal one, though not listed, or one of a supertype which is not part of the API, merged with them,
  or the method of a Java class overriding them,
  and, when the member is joined through several direct supertypes, the ones they override,
  like the `f(a: Int)` which the `override fun f(b: Int)` of `RM : RA` overrides, for `RJ : RM, RB`,
  unlike along a single path, like for `RJ3 : RM`, where `f(b = 1)` compiles,
  but a member of a generic class, which the compiler substitutes, also along a single path,
  like the `override fun put(r: T)` of `RQ<T> : GQ<T>` for `X : RQ<Int>`,
  deciding per parameter, so that only the ambiguous ones are named when the others agree,
  like `fun put(k: Int, v: String): String // named arguments prohibited for k: ambiguous parameter names`,
  of `put(k: K, v: V)` and `put(q: K, v: V)`, where `put(1, v = "")` compiles,
  while a method of a Java class takes the names the Kotlin members agree on, and else the ones of the first of them,
  like `override fun put(k: Int?, v: String?): String // named arguments prohibited for k: ambiguous parameter names`,
  as the names of a Java method never count.
  The method of a Java class merged with a function of an internal interface keeps its own modality,
  as the class wins: final, or abstract, also next to a function of a body,
  and when the internal function overrides the one of a public interface, listed in its place.
  The types of a Java method are nullable, or not, as the compiler reads its nullability annotations,
  like `@NotNull` of JetBrains, or `@Nullable`, and `@NullMarked`, of JSpecify,
  also the ones of the methods it overrides,
  and the ones of the other supertypes of a Java class inheriting the method without declaring it again,
  like the `bar(arg0: String)` of a Java class extending a class declaring `bar(String)`,
  and implementing an interface declaring `bar(@NotNull String)`,
  while a parameter told by none of them is of a platform type, nullable, as it accepts `null`.
  A type argument a Java class gives a supertype is a platform type as well, like the `String?` of the `take(T)` of a `Base<String>`,
  unless the class giving it, or the supertype, of a type parameter of a bound which is not nullable, is marked by `@NullMarked`,
  like `take(arg0: String)`, or the type argument is annotated, like the `String?` of the `get(): T` of a `Base<@Nullable String>`.
  A parameter of a type parameter of the Java method itself is nullable too, like `fun <T : CharSequence?> take(arg0: T?)`,
  unless the compiler takes the type parameter as given, whatever the type argument, so that `id<String>(null)` does not compile:
  one of an annotated bound, like `fun <U : Any> id(arg0: U): U` of `<U extends @NotNull Object>`,
  one bounded by such a one, like the `U` of `<T extends @NotNull Object, U extends T>`,
  or of a class marked by `@NullMarked`, unlike a method marked by itself, like `fun <T> take(arg0: T?)` of `@NullMarked <T> void take(T t)`,
  whose type parameter is nullable also as the element of a vararg, like `vararg arg0: T?`,
  and as a type argument of a covariant type parameter of a read-only collection type, like `arg0: List<T?>` of `List<T>`,
  where the mark tells the other types exactly, and nullable is what the compiler takes, like `take<String>(listOf(null))`,
  unlike as any other type argument, like of `Comparator<T>`, or as the element of an array, taking both `T` and `T?`, which no rendering tells.
  One referred to by its own bound, like by a `Comparable` of itself, stays nullable, like `fun <T : Comparable<T>?> sort(arg0: T?)`,
  also nested in a method marked by `@NullMarked`, like `arg0: List<T?>`, or `vararg arg0: T?`, of `<T extends Comparable<T>>`,
  though `sort<String>(null)` does not compile, as `null` is accepted for a type argument declared by Java, like `sort<BigDecimal>(null)`,
  the convention for any type parameter in a contravariant position of its bound,
  like of `Comparable<? super T>`, or of a function type taking it,
  as the compiler decides it by whether the own supertype of the type argument names it as a platform type, which no signature tells,
  and `null` is never rejected then where the compiler accepts it.
  An `Object` bound next to another one, like of `<T extends Object & Comparable<? super T>>`, is left out, like `T : Comparable<in T>?`.
  A method named with `$`, like `get$x()`, is rendered in backticks, like `` fun `get$x`(): String ``.
  The synthetic property which Kotlin reads a Java getter as is not listed as a member of its own,
  as Kotlin does not let it be referenced, like `Thread::name`, and it would repeat every getter,
  but hinted on the line above the getter, like `// also property: var name` above `fun getName(): String` of `java.lang.Thread`,
  a `var` when there is a setter taking the type the getter returns, like `setName(String)`,
  of a single parameter, which is no vararg, like of `setName(String...)`, whatever it returns, like a fluent setter,
  the first such one in the order of declaration of the Java class declaring them, like kotlinc takes it,
  the ones of a class before the ones of its supertypes, and the ones of several supertypes the most visible first,
  like the public `setX(Integer)` of an interface before the protected `setX(int)` of the superclass,
  also a private one, which cannot be called, and leaves the property a `val`,
  like a `private void setHidden(Integer)` next to `Integer getHidden()`, before the `setHidden(int)` of its superclass, also a Kotlin one,
  a platform type being the type of either nullability, like the `String!` of `setName(String)` for a `@NonNull String getName()`,
  and a `? extends Object` of a class marked by `@NullMarked` the `out Any` it stands for, unlike the `out Any?` of a `?`,
  like the `List<? extends Object>` of a getter set by `setF(List<Object>)`,
  while a setter stricter, or laxer, than the getter leaves it a `val`,
  like `setNick(@NonNull String)` of a `@Nullable String getNick()`, for which kotlinc reports `'val' cannot be reassigned`,
  unless the getter overrides one returning a supertype, which the setter sets,
  like `setWide(Object)` of a `String getWide()` overriding `Object getWide()`.
  An internal setter of a generic Kotlin class `D<T>` is an exception, as kotlinc 2.4.21 and 2.5.0 call it from another module anyway in some shapes,
  whatever type it takes, which leaves the property a `var` with no setter listed:
  on any class when the class of the getter is not a generic class above `D`, like a Java `Integer getP()` above `D`, or a Java class below `D`,
  and, below a generic class of the getter, like the `T getP()` of a `G<T>` above `D<T> : G<T>`, whatever `G` is given,
  only through a generic subclass of `D`, like `L<W> : D<Int>`, unlike `X : D<Int>` or `D<Int>` itself.
  A generic class is listed for its own type parameters, so a setter of the type a type argument gives,
  like a `setValue(String)` next to the `T getValue()` of a `Box<T>`, leaves the hint of `Box<T>` a `val`,
  while kotlinc assigns the property of a `Box<String>` by it.
  A protected setter of a public getter, which only a subclass can call, is told, like `// also property: var pr (protected set)`,
  unless the class is final, which leaves it a `val`, also when a public setter is declared after the protected one.
  The property is named like kotlinc names it, like `url` of `getURL()`, or `isActive` of `isActive()`, but none of `get` followed by a digit,
  for a method of a Java class, a JVM-only member of a built-in type, like `getStackTrace()` of `kotlin.Throwable`,
  or a Kotlin function overriding one of them, unlike any other Kotlin function,
  as one of the topmost declarations it overrides has to be a Java one,
  also when the class inherits it from both a Java interface and a Kotlin one,
  unlike a Java method overriding a Kotlin function, or the `isEmpty()` of `kotlin.collections.AbstractCollection`,
  whose only topmost declaration is the one of `Collection`,
  and only for a getter taking no parameters, neither generic, nor `void`,
  of a class without a property of the same name, which Kotlin reads instead, like `key` of `java.util.Map.Entry` of `getKey()`,
  also a property of another type, unrelated to the getter, like a `val title: Int` next to the `getTitle(): String`
  of a Java superclass, which is inherited next to it.
  Resolving the name of the synthetic property, like `com.example.MyThread.name`, finds the getter so hinted,
  and the setter of a `var`, like `fun setName(arg0: String?)`, but no overload of it,
  next to the other members, and the extensions, of the name, which are no properties, like a function `name()`,
  or which Kotlin does not read instead, like an extension property `val MyThread.name: Int`, even of the same package.
* A typealias is rendered as its declaration,
  like `typealias ArrayList<E> = java.util.ArrayList<E>` for `kotlin.collections.ArrayList`,
  as a Java class it might expand to is not rendered,
  while a member of a typealias of a class without type arguments, like `com.example.Alias.member`,
  is resolved as the member of that class,
  following the declaration of the typealias when it is deprecated,
  but neither a class nested in it, nor its companion object by its name, like `com.example.Alias.Nested`,
  or `com.example.Alias.Companion.create`, which Kotlin does not resolve through a typealias, unlike `Alias.create()`.
  A member of a typealias of a Java class, like `kotlin.collections.ArrayList.add`,
  is not resolved, as a Java class is not rendered,
  and of a typealias of a class with type arguments, like `typealias Names = List<String>`, or `typealias Box<T> = Holder<T>`,
  also of an inner class of an outer class with them, like `typealias StringInner = Outer<String>.Inner`,
  only what is called on the name of the class, like `com.example.Box.create` of the companion object of `Holder`,
  or of an extension on it, as the members of the class would not tell the type arguments.
  Typealiases are found by the classpath scan only.
* The Kotlin built-in types, like `kotlin.String` or `kotlin.collections.List`,
  which are mapped to the JVM types and have no class files of their own,
  are rendered like any other class from their declarations in the `.kotlin_builtins` metadata of the standard library,
  like `class Int private constructor() : Number, Comparable<Int>`, or `object Unit`,
  together with their companion objects, like the one of `kotlin.Int`, whose members also resolve by the name of the type,
  like `kotlin.Int.MAX_VALUE`.
  The ones with Kotlin metadata of their own, like `kotlin.UInt`, are rendered from it.
  `kotlin-reflect` only tells the deprecations of their members, which the `.kotlin_builtins` metadata does not carry,
  and the members of their JVM types only, like `String.chars()`,
  whose parameters are named after their positions, like `Throwable.printStackTrace(arg0: java.io.PrintStream?)`,
  as the JDK is compiled without their names, which Kotlin does not let a call to a Java method name anyway,
  and whose parameters of the platform types of Java, like `Throwable!`, accepting `null`, are nullable,
  like `Throwable.initCause(arg0: Throwable?): Throwable`,
  but the JDK members newer than the ones mapped to the built-in type, like `String.indent(Int)` or `String.strip()`,
  which the compiler does not call, and kotlin-reflect tells deprecated as "not fully supported by Kotlin compiler",
  and the ones the compiler hides, like `Enum.getDeclaringClass()`, or `List.reversed()` of JDK 21,
  whose calls resolve to the extensions instead, like `fun <T> Iterable<T>.reversed()`.
  The mutable collection types also list the members of their JVM types only,
  like `MutableCollection.removeIf(arg0: java.util.function.Predicate<in E>)`, or `MutableList.removeFirst()` of JDK 21,
  and the types the compiler enhances as definitely not nullable are rendered so,
  like `MutableMap.merge(arg0: K, arg1: V & Any, arg2: java.util.function.BiFunction<in V & Any, in V & Any, out V?>): V?`,
  or as just the type argument given for `V` when it is not nullable anyway, like the `Int` of a `HashMap<String, Int>`, or a `V : Any`.
  The overrides of these members by a Java map inherit the enhancement,
  also of a narrower key type, like `merge(String, V, BiFunction)` of a `StringKeyMap<V> extends HashMap<String, V>`.
  An extension hiding a member of the same signature, annotated with `@kotlin.internal.HidesMembers` in the standard library,
  is listed in place of that member, while a member accepting more arguments is still listed next to it,
  like `Throwable.addSuppressed(arg0: Throwable?)`, called by `addSuppressed(null)`,
  next to `Throwable.addSuppressed(exception: Throwable)`, called for any other argument.
  The body of a built-in type also lists the extensions of the standard library reading like its members,
  without their receivers, like `fun fill(value: E)` of `fun <T> MutableList<T>.fill(value: T)` in `interface MutableList<E>`,
  sorted by name together with its members, while the other ones are listed after it, with their receivers,
  like `fun String?.orEmpty()`, callable also on `null`, or `fun Iterable<Int>.sum()`,
  or the ones on a projected receiver whose parameters would read narrower in the body than they are,
  like `fun <T> MutableCollection<in T>.plusAssign(elements: Array<T>)`, taking an array of any subtype of `E`,
  unlike `plusAssign(elements: Iterable<E>)`, read the same in the body of `interface MutableCollection<E>`.
  Only the extensions of the public `kotlin.*` packages of the standard library, and of `kotlin-reflect`,
  like `KClass.memberFunctions`, are listed for the built-in types,
  told by the Kotlin module declaring them, also when merged into one jar, like a shadow jar,
  not the ones of the other libraries declaring `kotlin.*` packages,
  like `kotlin-metadata-jvm`, `kotlin-test`, or `kotlin-scripting`,
  but the ones of any library on their companion objects, like `fun Int.Companion.serializer()` of kotlinx.serialization.
  When the `.kotlin_builtins` resources cannot be read, like when the standard library is a named module,
  whose resources are encapsulated, a warning is logged, and the built-in types are described by `kotlin-reflect` instead,
  approximately, from their JVM types, without their companion objects,
  still listing the extensions of the companion objects, like `String.Companion.format()`, told by kotlin-reflect,
  and without the mutable collection types,
  which `kotlin-reflect` cannot tell apart from their read-only counterparts.
* The function types are resolved by their Kotlin names, like `kotlin.Function1` of `(P1) -> R`,
  or `kotlin.coroutines.SuspendFunction0` of `suspend () -> R`, listing the extensions on the function types,
  like `(suspend () -> T).startCoroutine(…)`,
  of any library, like `(() -> T).asFlow()` of kotlinx-coroutines, unlike for a built-in type, as there are few of them.
  The compiler synthesizes these classes, so they are rendered like declared in the standard library sources,
  like `interface Function1<in P1, out R> : Function<R> { operator fun invoke(p1: P1): R }`.
  A function type with a receiver, or with context parameters, is of the same class,
  like `String.() -> Unit` and `context(String) () -> Unit` are both `kotlin.Function1`.
  A class implementing a function type, like `class Handler : (Event) -> Unit`,
  lists the extensions of its function type class as well, whatever their type arguments,
  and inherits its `invoke` operator, like `operator fun invoke(p1: Event)`.
  The function reference types, like `kotlin.reflect.KFunction1`, are resolved the same way,
  like `interface KFunction1<in P1, out R> : KFunction<R>, Function1<P1, R>`,
  listing also the extensions on `KFunction`, like `KFunction<*>.javaMethod`.
* The extensions on a type parameter bounded by a type,
  like `fun <T : Comparable<T>> T.coerceAtLeast(minimumValue: T): T`,
  are listed among the extensions of the bound,
  and with multiple bounds, like `where T : A, T : B`, only for the types satisfying all of them,
  also through a Java supertype, like `java.io.Closeable` of `java.io.FilterInputStream`.
  Like any extension of a supertype, they are listed for the subtypes of the bound among the built-in types,
  but not for the other classes when the bound is a `kotlin.*` or `java.*` type,
  so that, e.g., a class implementing `CharSequence` is not flooded with the generic extensions of the standard library,
  unless the class satisfies all the multiple bounds,
  like of `R.contains(element: T?)` where `R : ClosedRange<T>, R : Iterable<T>`,
  or the bound is `Comparable`, whose few extensions are listed for a class comparable to itself,
  like `class Version : Comparable<Version>`, as told by the Kotlin metadata, but not for an enum class.
  The extensions declared in the package of the class itself are listed on any of its supertypes, though,
  like next to it, also on the `kotlin.*` and `java.*` ones, and on `Any`.
  For example, `fun List<Order>.total()`, or `fun <T : List<Order>> T.largestFirst()`,
  is listed for `interface Orders : List<Order>`, and for `class OrderList : ArrayList<Order>()`.
  This holds only when the type arguments of the supertype are known,
  from the Kotlin metadata, or from the generic signatures of the Java supertypes.
  A type argument passed through a Java supertype is a platform type, of either nullability,
  like `String!` of `Box<String!>`, unless the supertype uses its type parameter as `T & Any`, or as `T?`.
  So is a type parameter of a generic class, like `V!` of `interface Pair<V> : JavaBox<V>, Other<V>`,
  for which `fun <P> P.ext() where P : Box<String?>, P : Other<String>` is listed, as `Pair<String>` is both,
  while the type arguments of a Kotlin type passed through Java stay as they are, like `V?` of `JavaBox<List<V?>>`.
  An extension is listed for a generic class when one type argument of the class fits all the positions its type parameter is matched in,
  as nullable, like `V?`, as definitely not nullable, like `V & Any`, or as a platform type, satisfying its bounds,
  like `fun Map<String?, String>.ext()` for `interface Index<V> : Map<V, V & Any>`, of `Index<String?>`,
  but not `fun Box<String?>.ext()` for `interface NotNullBox<V> : Box<V & Any>`.
  A bound which is another type parameter, also of an outer class, is checked against the types both take:
  `fun <P> P.ext() where P : Box<String>, P : Other<Int>` is not listed for `interface Pair<V, X : V> : Box<V>, Other<X>`,
  as `Int` is no `String`, nor is `fun Other<String>.ext()` for `inner class Inner : Other<O>` of `class Outer<O : Number>`.
  Matched against the type parameters of the extension, a type parameter of the class takes one type in all its invariant positions too,
  satisfying the bounds of both:
  `fun <T> Two<T, Box<T>>.ext()` is not listed for `interface Same<V> : Two<V, V>`, as no `T` is a `Box<T>`,
  nor `fun <T : Any> Two<T?, T>.ext()`, as no `T : Any` is a `T?`,
  nor `fun <T> Two<MutableList<T>, List<T>>.ext()`, as no mutable list is a read-only one, unless it is a platform type of Java,
  nor `fun <T, U : T> Map<T, U>.ext()` for `interface Codes<V : Enum<V>> : Map<V, String>`, as no enum class is a supertype of `String`.
  `Nothing`, or `Nothing?`, does not count as a type argument of the class making an extension callable,
  so that an extension callable only on `X<Nothing>` is not listed for `X`,
  like `fun Producer<Int>.ext()` for `interface Texts<V : CharSequence> : Producer<V>`, of `interface Producer<out T>`,
  or `fun <T : Enum<T>> Map<T, String>.ext()` for `interface Keys<V> : Map<V, V>`,
  as no type but `Nothing` is a subtype of both the final `Int`, or `String`, and of `CharSequence`, or of an enum class,
  nor when no type which can be declared is one, like for `fun Producer<Sealed>.ext()` on `Texts`, of a sealed class of another module,
  unless one of its subclasses on the classpath is a `CharSequence`, or an open one can be extended into one.
  A type parameter of the class in a position of a type parameter of the extension which an invariant position makes `Nothing`
  is only `Nothing` too, like `V` of `interface Pins<V> : Pair<MutableList<Nothing>, V>` for `fun <T> Pair<MutableList<T>, T>.ext()`,
  of `interface Pair<A, out B>`, unless the position is contravariant, which any type is then.
  A type nesting `Nothing` counts as a type argument only where it mirrors a `Nothing` the supertypes of the class fix,
  like `Sink<Nothing>` for `V` of `interface Pins<V> : Pair<MutableList<Nothing>, V>` and `fun <T> Pair<MutableList<out T>, Sink<T>>.ext()`,
  not where only the type argument chosen puts it in, like `List<Nothing>` of `interface Ints<V : List<Int>> : Producer<V>`
  for `fun <T : CharSequence> Producer<List<T>>.ext()`.
  Nor does a star projection, like `Pair<*, String>` of `interface Pair<K : Number, V : K> : Box<V>`,
  which makes `fun Box<String>.ext()` callable, though no `Pair<K, String>` can exist.
  An extension of the package of the class on a `kotlin.*` or `java.*` supertype, bounded by itself, like `fun <T : Comparable<T>> Map<T, T>.ext()`,
  is listed for a generic class when it can be called for some type argument tried,
  like `String`, `Int`, a type the extension names, or a type which can be declared, like `interface X : List<X>, Comparable<X>`:
  for `class SameKeyMap<V> : HashMap<V, V>()`, of `SameKeyMap<String>`, but not for `interface Scores<V> : Map<V, Comparable<V>>`,
  and `fun <T : Comparable<T>> Map<T, List<T>>.ext()` for `SameKeyMap`, of `SameKeyMap<X>`,
  but not for `interface Names<V : CharSequence> : Map<V, V>`, as no type is both a `CharSequence` and a `List` of itself,
  their `get(index: Int)` returning other types, unlike a `List<Char>`,
  nor for a type parameter bounded by a final class, which is no `Comparable`.
  Each combination of the types tried is tried only for a class of a few type parameters;
  for more of them, only some of the combinations are.
  A JDK interface named as a supertype, like `abstract class Orders : java.util.List<Order>`,
  is the Java one, with the supertypes Java declares,
  so that `fun Collection<Order>.count()` is listed for it, but not `fun List<Order>.total()`, as the compiler tells,
  and so is one named as a receiver, of invariant type parameters,
  like `fun java.util.List<out Any>.ext()`, listed for it, but not `fun java.util.List<Any>.ext()`,
  and so is one named in a type argument, whose projection its supertypes keep,
  like `MutableCollection<out String>` of `interface Boxes : Box<java.util.List<out String>>`.
  An extension declaring type parameters is listed when a call without arguments, like `orders.ext()`, compiles,
  that is when the compiler infers them from the receiver, and from their bounds,
  also the bounds referring to each other, like `<A : Comparable<A>, B : A> Sink<B, A>.ext()`,
  which depends on the order they are declared in.
  A type parameter which only a type argument given explicitly tells, like `W` of `fun <T : Comparable<T>, W> Sink<T>.ext()`,
  is taken as given, like in `sink.ext<_, Unit>()`, where the compiler checks the types inferred for the other ones against their bounds,
  unless no type but `Nothing` can be given for it, which does not count either, like `W` of `W : Nothing`,
  or of `W : Sealed, W : CharSequence`, of a sealed class of another module none of whose subclasses is a `CharSequence`,
  and a reified type parameter cannot be inferred as an intersection of types, nor as `Nothing`.
  One whose bound refers to an inferred type parameter, like `W` of `fun <T : Comparable<T>, W : T> Sink<T>.ext()`, is inferred with them,
  also next to a function type, and so is one which a bound of an inferred one refers to, like `E` of `T : List<E>`:
  the extension is listed when `sink.ext()` compiles, not when only a call giving such a type parameter explicitly does,
  like `sink.ext<_, Nothing>()`, or `sink.ext<_, String>()`.
  The inference of the Kotlin compiler is modelled for that, and where it is not,
  like for the projected type arguments, or for a type parameter the value parameters refer to,
  the extension is rather listed than left out.
  It applies on `Comparable` of an enum class too,
  like `fun <T : Comparable<T>> T.isBetween(low: T, high: T)` declared next to `enum class Level`,
  unlike the extensions of the standard library on `Comparable`, which are never listed for an enum class.
  It does not apply to the classes of the `kotlin.*` and `java.*` packages themselves,
  whose extensions of their own packages are the ones of the standard library.
  The ones on `T : Comparable<T>` are not listed for a final type comparable only to itself, which pins `T` to it,
  like `Int`, or an enum class, also one whose entries have bodies,
  when it declares a more specific overload, a member, or an extension on the type itself,
  taking the same parameters, of the same names, where `T` stands for the type,
  like `fun <T : Comparable<T>> T.coerceAtLeast(minimumValue: T): T` next to `fun Int.coerceAtLeast(minimumValue: Int): Int`,
  called instead, unless the type argument is given explicitly, like `5.coerceAtLeast<Int>(3)`.
  Any other one is listed, as its type parameter can be inferred as a supertype,
  or it can be called with other arguments, like `5.coerceIn(null, 10)`, or `5.rangeTo(that = 6)`.
  So is an extension property on such a `T` next to an extension property of the same name on the type itself,
  of the same package, without context parameters,
  like `val <T : Comparable<T>> T.rank` next to `val Version.rank`, read instead.
* An extension which Kotlin never calls on a class, as a more specific one of the same name, of the same package, is called instead,
  is not listed for it, nor resolved by its name, unless the class is a built-in type,
  or the extensions are of the `kotlin.*` and `java.*` packages, some of which the standard library lowers the priority of:
  the more specific one is on a class without type arguments, the class itself, or one of its supertypes, like `val Order.total`,
  and the other one on a class it is a subclass of, without type arguments, like `val Entity.total`,
  or on a type parameter bounded only by such classes, like `val <T : Entity> T.total`,
  but not a nullable one, like `val Entity?.total`, or `val <T : Entity?> T.total`,
  which alone is called on a nullable receiver, like `nullableOrder.total`, also on a nullable value of an object,
  unless the more specific one is nullable too, like `val Order?.total`,
  or the extensions are called on the name of the class whose companion object extends the class, which is never `null`,
  neither of them with context parameters, nor with type parameters of their own, but the one of the receiver.
  An extension property is shadowed so also when it is a `var`, as Kotlin assigns the more specific one,
  and an extension function next to one taking the same parameters, of the same names, none of the type parameter of the receiver,
  like `fun Entity.describe(x: Int)` next to `fun Order.describe(x: Int)`,
  while a call giving explicitly the type argument, like `order.describe<Entity>(1)` of `fun <T : Entity> T.describe(x: Int)`,
  which would reach the other one, is not told.
* An extension which Kotlin never calls on a class, as a member of the class is always called instead, is not listed for it,
  nor resolved by its name, unless the class is a built-in type:
  an extension property next to a member property of the same name, without context parameters,
  or next to a public getter of a Java supertype which Kotlin reads as a synthetic property of the name,
  like `val Bar.title` next to `getTitle()`,
  and an extension function next to a member function taking the same parameters, of the same names,
  and maybe more of them, all optional, like `fun put(x: Int, more: Int = 0)`, or `fun clear(vararg x: Int)` next to `fun Bar.clear()`,
  unless the last parameter of the extension might take a lambda, which the last one of the member would be given,
  each accepting every argument of the parameter of the extension:
  of the same type, also nullable, of a supertype without type arguments, as `Nothing` is a subtype of any type,
  or of a type parameter of the member, unbounded, or bounded by the types accepting the argument,
  like `fun <T> put(x: T)`, `fun <T : Number> put(x: T)`, `fun put(x: Int?)`, or `fun put(x: Number)`, next to `fun Bar.put(x: Int)`,
  but not a bounded one next to a type which a lambda, or a function reference, is converted to,
  a function type, a functional interface, any Java interface, or a type parameter which might be one of them,
  as `bar.run { }` is converted to the `Runnable` of `fun Bar.run(x: Runnable)`, but not to the `T` of `fun <T : Runnable> run(x: T)`,
  unless bounded by `Any` only, inferred as the type of the lambda, like `fun <T : Any> run(x: T)`,
  or of a supertype with type arguments accepting its ones, by their variance:
  the same ones, like `fun addAll(x: Collection<String>)` next to `fun Bar.addAll(x: List<String>)`,
  the supertypes of the covariant ones, and the subtypes of the contravariant ones, also projected so,
  like `fun addAll(x: Collection<CharSequence>)`, `fun addAll(x: Collection<out CharSequence>)`,
  or `fun sortWith(x: Comparator<in String>)` next to `fun Bar.sortWith(x: Comparator<CharSequence>)`,
  star projections, like `fun addAll(x: Collection<*>)`, a contravariant `Nothing`, like `fun sortWith(x: Comparator<Nothing>)`,
  or what a star projection of the extension is at least, a bound of its type parameter,
  like `fun read(x: Source<Any>)` next to `fun Bar.read(x: Source<*>)` of `interface Source<out T : Any>`,
  also a type parameter of the member, inferred from the type argument,
  like `fun <T> addAll(x: Collection<T>)`, or `fun <T : CharSequence> addAll(x: Collection<T>)`, next to `fun Bar.addAll(x: List<String>)`,
  but only one referred to once, bounded by no type parameter, and not from a projection nested in a type argument,
  like `fun <T> addAll(x: Collection<Box<T>>)` next to `fun Bar.addAll(x: List<Box<*>>)`,
  where an inner class of a generic class accepts the same one, of an outer type which its outer type accepts,
  like `fun put(x: Outer<out CharSequence>.Inner)` next to `fun Bar.put(x: Outer<String>.Inner)`,
  a supertype of a function type its subtypes, like `fun run(x: Function<CharSequence>)` next to `fun Bar.run(x: () -> String)`,
  also of a suspend one, like `fun run(x: Function<String>)` next to `fun Bar.run(x: suspend () -> String)`,
  or `fun run(x: KFunction<String>)` next to `fun Bar.run(x: KSuspendFunction0<String>)`,
  but only `Function<*>`, or `Function<Any?>`, a function type returning `Unit`,
  as a reference to a function returning a value is coerced to it, like `bar.run(::describe)` of `fun Bar.run(x: () -> Unit)`, while it is no `Function<Unit>`,
  and only a function type returning `Unit`, or `Any?`, the function type returning `Unit` of the same shape,
  or a type parameter which every type satisfies, like `fun <R> run(x: () -> R)`, also through another one, like `Q` of `<R, Q : R>`,
  not `fun run(x: () -> Any)`, as `bar.run(::nullable)` of a function returning `String?` is coerced to `() -> Unit` only,
  nor `fun run(x: () -> Unit?)`, or `fun <R : Unit?> run(x: () -> R)`, which `bar.run(::describe)` is not coerced to,
  also of suspend function types, like `fun run(x: suspend () -> Any)` next to `fun Bar.run(x: suspend () -> Unit)`,
  or `fun run(x: (String) -> Unit)` next to `fun Bar.run(x: KFunction1<String, Unit>)`,
  but a suspend function type not one which is not suspend, as `bar.run(fun() {})` is not converted to it,
  while a function type of the parameter itself, not a type argument, accepts only one of as many context parameters and receivers,
  as `fun run(x: String.() -> Unit)` does not take the lambda of `bar.run { s -> }`, which `fun Bar.run(x: (String) -> Unit)` takes,
  but for a function type taking the receiver as its only parameter, which takes every lambda of the other one,
  like `fun run(x: (String) -> Unit)` next to `fun Bar.run(x: String.() -> Unit)`, unlike `(String, Int) -> Unit` for `bar.run { }`,
  where a type parameter of the class stands for what the type argument of the receiver of an extension on the class itself tells:
  the type argument, like `fun put(x: T)` of `class Box<T>` next to `fun Box<String>.put(x: String)`,
  also a type parameter of the extension, like `fun addAll(x: Collection<T>)` next to `fun <T> Box<T>.addAll(x: List<T>)`,
  some supertype of a contravariant one, or of one projected so, like next to `fun Box<in String>.put(x: String)`,
  also nullable, like next to `fun Box<in String?>.put(x: String?)`,
  accepted also in a contravariant position nested in another one, like `fun put(x: Sink<Sink<T>>)` of `class Box<in T>`,
  and some subtype of a covariant one, like of `class Box<out T>`, as a `Box<Nothing>` is a `Box<String>` too,
  which accepts nothing, but in a contravariant position,
  like `fun compare(x: Comparable<T>)` next to `fun Box<String>.compare(x: Comparable<CharSequence>)`,
  while next to a parameter of the extension of a type which a lambda, or a function reference, is converted to,
  the type parameter of the class stands only for the very type argument, or for some subtype of it,
  or for some supertype of a functional interface extending `Any` only, like `Runnable`, as `Any` takes a lambda too,
  as a lambda is typed against the type of the extension, but not against what the receiver only tells of the type parameter,
  like `box.put { s -> }` of `fun <T> Box<T>.put(x: T)` on a `Box<String.() -> Unit>`,
  or `box.put { it.length }` of `fun Box<in (String) -> Unit>.put(x: (String) -> Unit)`, which call the extensions,
  where a type parameter of the extension is accepted like its bound,
  like by `fun put(x: Bar)` next to `fun <T : Bar> T.put(x: T)`, also one bounded by another one, like `U : T`,
  like the class itself, when it is final, and the type parameter is the receiver bounded by it,
  like by `fun put(x: Box<Bar>)` of `class Bar` next to `fun <T : Bar> T.put(x: Box<T>)`,
  or like the type argument of the supertype which is the receiver of the extension,
  like by `fun put(x: String)` of `object Strings : Base<String>` next to `fun <T> Base<T>.put(x: T)`.
  A member property of a function type without parameters shadows an extension function without parameters too,
  like `val run: () -> Unit` next to `fun Bar.run()`,
  and so does a member property of a type with an `operator fun invoke` accepting every call of the extension, like a member function,
  also with the named arguments, like `val run: Task` of `class Task { operator fun invoke(x: Int) }` next to `fun Bar.run(x: Int)`,
  and next to an infix extension, when the `invoke` is infix too, called also for `foo run 1`,
  where the type parameters of the type stand for its type arguments, like `T` of `operator fun invoke(x: T)` of `val run: Task<Int>`,
  or of a Java type with an `invoke` method without parameters, or with a vararg only,
  as Kotlin passes no named argument to a Java method,
  and a public getter of a Java supertype returning such a type, read as a synthetic property,
  like `Task getRun()` next to `fun Bar.run()`.
  The members are the public ones, also the inherited ones,
  of a companion object for the extensions called on the name of its class,
  and of any other class, or object, for the ones called on its instance,
  but the ones which can be called on a nullable receiver, like `fun Bar?.ext()`, where no member can,
  also on a nullable value of an object, unlike on the name of a class.
  An extension which can be called another way is listed:
  with a default argument, with a named one, like `fun Bar.put(y: Int)`, as an operator, or infix, when the member is not,
  or with type arguments which only the caller tells, like `foo.parse<Int>()` of `fun <R> Bar.parse()`,
  unless the member takes as many of them, whatever they are, like `fun <T> parse()`,
  while a call giving explicitly the type arguments which are otherwise inferred,
  like `foo.ext<Bar>()` of `fun <T : Bar> T.ext()`, which would reach the extension next to a member `fun ext()`, is not told.
  The extensions on an unbounded type parameter, like `let` or `also`, are listed only for the classes of their own package,
  like the extensions on `Any` there, like `fun <T> T.describe()` next to `class Order`,
  but not for the classes of the other packages, nor for the ones of the `kotlin.*` and `java.*` packages,
  as `let` would be listed for every one.
* The types of the `kotlin.*` packages are rendered with simple names, as LLMs know them well,
  and so are the types of the package of the rendered class, or of the file facade, relative to it,
  like `Outer.Nested`, while the other types are fully qualified, to avoid ambiguity.
* The extensions are listed under the `// from …` header of the package, or the object, to import them from,
  which is the Kotlin package also for a file facade compiled with `@JvmPackageName`,
  like `kotlin.collections` of `Map.getOrDefault()` of `kotlin.collections.jdk8.CollectionsJDK8Kt`.
* Only the declarations which can be used from the user code are rendered:
  never the private or internal ones,
  the protected ones only of a class which the user code can subclass, maybe indirectly,
  or of the companion object of one —
  an open or abstract class with a constructor other than a private one,
  as even an internal one can be called by a public open subclass in its own module,
  or a sealed class with such a subclass —
  and never the ones deprecated with the `HIDDEN` level,
  or with `@DeprecatedSinceKotlin(hiddenSince = …)` not newer than the standard library of the class loader.
  But an abstract one, hidden, or internal, which a concrete subclass still has to implement,
  as kotlinc 2.4.21 and 2.5.0 tell, "does not implement abstract base class member", or "inherits invisible abstract member",
  declared, or inherited, also through a Java class, and not implemented,
  is noted on top of the body of a class which the user code can subclass,
  like `// must implement hidden: fun hid(x: Int): Int`,
  or, of an internal one, which no subclass outside its module can implement, as kotlinc rejects an override there,
  `// cannot be subclassed outside its module: internal abstract fun reset(): String`,
  or `// cannot be subclassed outside its module: internal abstract var count: Int` of a property,
  with the type arguments of the supertypes substituted, but without its deprecation,
  also when a hidden abstract override declares a member with a body of an interface abstract again,
  unless a visible member which a concrete subclass implements in its place is listed,
  like an abstract one of its signature, or one merged with it, which the compiler picks instead,
  as no call can name it, so that it is not resolved either.
  The exception is a property declared by a primary constructor parameter of a data class, or a value class,
  which cannot be declared without it,
  so it is rendered with its visibility, like `private val b: Int`,
  or its deprecation, like `@Deprecated("Replaced", level = DeprecationLevel.HIDDEN) val a: Int`.
  An open class with only private constructors is assumed not to be subclassed,
  even though an open class nested in it might subclass it.
  Likewise, the `open` modifier of a member, and the `final` one of an override,
  are rendered only in a class which the user code can subclass,
  as all the members of any other class are final to it,
  like the ones of a sealed class without such a subclass,
  or of an enum class, even when its entries override them.
  The same rule applies to the setter of a `var`:
  when it cannot be called, like with `private set`, or `@set:Deprecated(level = HIDDEN)`,
  the property is rendered as a `val`,
  while a setter which can be called, but is narrower than the property,
  like the `protected set` of an open class, is rendered on its own line:

  ```kotlin
  var count: Int
      protected set
  ```

  An override of a `var` is the exception, as a `val` cannot override a `var`:
  it stays a `var`, with its setter rendered with its actual visibility,
  like `protected set` in a final class, even though the setter cannot be called there.
  Conversely, a `var` whose getter only is hidden, like with `@get:Deprecated(level = HIDDEN)`,
  can still be assigned, but not read,
  so it is rendered with that annotation, like `@get:Deprecated("Replaced", level = DeprecationLevel.HIDDEN) var a: Int`,
  unless its setter cannot be called either.
* The same rule applies to the classes, which are neither listed, nor resolved, nor found,
  together with everything declared within them,
  also when they cannot be used for another reason, like the synthetic ones,
  or the serializers generated by kotlinx.serialization.
  A class nested in a class whose class file is absent from the classpath is assumed to be part of the API,
  unlike the one nested in a class whose class file cannot be read.
  A class relocated by shading, whose Kotlin metadata keeps its original name,
  is resolved, found, and listed by its relocated name,
  together with its enclosing classes, its nested classes, its companion object, and its sealed subclasses,
  while the types its declarations refer to keep their original names.
  So do the types of the members inherited from a relocated Java class,
  and the class named in their `// inherited from` header,
  as far as the relocation is told by the class files,
  or by a relocated Kotlin class itself, whose metadata keeps its original name,
  also when it is relocated to the root package,
  or when only the Java class refers to it, the inheriting class telling no relocation,
  and a Kotlin class of the root package keeps its name, also next to a class relocated there,
  unlike a Java class relocated there, which cannot be told from a class of the root package,
  and keeps its relocated name,
  while a Java class of the root package taken by a member inherited by a class relocated to the root package
  is named like a class of its original package.
  A declaration within a protected class, like a protected companion object,
  resolved directly, follows a comment telling that class,
  like `// in protected companion object Outer.Named`,
  as only the subclasses of its outer class can use it.
* A class, a constructor, a function, or a property deprecated with the `WARNING` or the `ERROR` level,
  which can still be referred to,
  is rendered with its `@Deprecated` annotation inline, telling what to use instead, like:

  ```kotlin
  @Deprecated("Use uppercase() instead.", ReplaceWith("uppercase(Locale.getDefault())"), level = DeprecationLevel.ERROR) inline fun String.toUpperCase(): String
  ```

  The accessors of a `var` deprecated on their own keep their targets,
  as only the reading, or only the assigning, is deprecated,
  like `@set:Deprecated("Assign y", level = DeprecationLevel.ERROR) var x: Int`,
  while a `var` rendered as a `val` is deprecated as a whole by the higher of the deprecations of the property and its getter.
  The level is the one in effect for the standard library of the class loader,
  also when told by `@DeprecatedSinceKotlin`, as for the declarations of the standard library,
  and it is rendered unless it is the default `WARNING`.
  The user code is assumed to be compiled with the API version of that standard library:
  a lower `-api-version`, which the class loader does not tell,
  might still allow a declaration which is rendered with a higher level, or not rendered at all as hidden.
  When this library is shaded with a relocated `kotlin` package,
  the version of the standard library bundled with it is assumed instead.
  To keep the signature compact,
  only the first line of the message is rendered, followed by `…` if there are more,
  and only the expression of `ReplaceWith`, without its imports.
* A class compiled with `-Xcontext-receivers` by a Kotlin compiler before 2.2 keeps its legacy context receivers in its header,
  without names, as a class cannot declare context parameters,
  marked with a comment, as Kotlin 2.2+ cannot compile such a header:
  `context(Logger) /* legacy context receivers, not compiled by Kotlin 2.2+ */ class Foo`.
  The legacy context receivers of its functions and properties are rendered as their context parameters,
  like `context(_: Logger) fun bar()`, which Kotlin 2.2+ compiles.
* A class header without a constructor, like `class Foo`, means the implicit public constructor without parameters,
  as in Kotlin,
  so an explicit one is rendered whenever it differs,
  like `class Foo()` next to the secondary constructors listed in the class body,
  or `open class Foo protected constructor()`, callable only from a subclass.
  A class without any constructor callable from the user code,
  which can neither be instantiated, nor subclassed there,
  is marked with `private constructor()`, like `open class Base64 private constructor()`.
  The marker is a convention, not the actual signature:
  the constructors might be internal, or take parameters,
  like the ones of `IntProgression`, `Instant`, or `Uuid`,
  while the properties declared by its primary constructor are rendered in the class body.
  A data class, or a value class, cannot be declared without the parameters of its primary constructor,
  each declaring a property,
  so they are rendered after the same `private constructor` marker, with the actual visibility of their properties,
  like `@JvmInline value class Duration private constructor(private val rawValue: Long)`.
  An object, an enum class, a sealed class, an interface, or an annotation class is not marked,
  as its kind already tells how it can be created, if at all.
  Neither are the headers of the nested classes and the sealed subclasses listed in their outer class,
  which are only references, rendered without constructors,
  while resolving such a class by its own name renders its constructors.
* The sealed subclasses are listed in their sealed class first, sorted by their names,
  relative to the sealed class when nested in it, or else to their package,
  where an inner class declared in another generic class is qualified with the type parameters it refers to,
  like `inner class Outer<T>.Sub : Sealed<T>`,
  and the companion object of another class is referred to as an object, like `object Holder.Companion : Sealed`.
  So is an inner class of a generic class resolved directly,
  like `inner class Outer<T>.Inner : Comparable<T>`,
  as nothing else in its listing declares the type parameters of its outer classes.
  When the class file of such an outer class is absent from the classpath,
  the names of its type parameters are not known,
  and the ones the inner class refers to are named by their ids in the metadata, like `Outer<T0>.Inner`,
  followed by `_` when the inner class, one of its outer classes read, or one of their members,
  declares a type parameter of the same name, like `Outer<T0_>.Inner<T0>`.
  The ones it does not refer to are not known, nor how they are split between two such outer classes,
  so that all of them are given to the innermost one, like `Mid<T0, T1>.Leaf`.
  A sealed subclass which cannot be listed is still told with a comment following them,
  as a `when` expression has to cover it:
  `// sealed subclass not found: com.example.Sub` when its class file is missing from the classpath,
  or `// sealed subclass could not be read: com.example.Sub` when it is present, but cannot be read,
  like without the Kotlin metadata.
  The ones which are not part of the API, like the internal ones, are omitted,
  told by `// sealed subclasses not part of the API omitted`,
  as a `when` expression covering the listed ones still needs an `else` branch.
* A member overriding a member of a supertype is marked `override`,
  told by the Kotlin signatures, as the compiler does.
  A generic function overrides one whose type parameters are of the same bounds, in any order,
  like `fun <T> two(x: T) where T : Comparable<T>, T : CharSequence` the `<T extends CharSequence & Comparable<T>> void two(T)`
  of a Java superclass, though they are erased to other JVM types, also when taking an array, or a vararg, of the type parameter,
  a bound of a Java method being a platform type, declared of either nullability, also where it is nested,
  like `T : CharSequence?` of the `T extends E` of a `Base<CharSequence>`,
  unless the Java method tells it, by an annotation, or by `@NullMarked`, which tells the type parameter it takes too,
  unlike an annotation of the bound, which tells neither it, nor the types nested in the bound, but annotated themselves,
  like `override fun <T : CharSequence> notNull(x: T?)` of `<T extends @NonNull CharSequence> void notNull(T)`,
  an annotated collection still of either mutability, like `List<List<String>>` of `List<@NonNull List<String>>`,
  so that neither `where T : Comparable<T>?, T : CharSequence?`, nor `two(x: T?)`, overrides the `two(T)` of a marked class,
  while one of another bound is an overload, listed next to the inherited one, also by the subclasses inheriting both,
  like `fun <T : CharSequence> sort(x: T)` next to `fun <T : Comparable<T>> sort(x: T)`,
  also one bounded by a type parameter of its class, like `fun <T : X> sort(x: T)`, whatever the bound of `X`,
  or of one more bound, like `where T : Comparable<T>, T : Any`, also when both are erased to the same JVM signature.
  An internal member of a supertype can be overridden only in its own module, or in a friend module,
  like the test module of the main one,
  which the metadata does not tell, as unrelated modules might share a module name,
  like the default `main` of `kotlinc` without `-module-name`,
  so the JVM methods of the overriding class, mangled with the module name, like `reset$core`, are the evidence.
  A `@PublishedApi internal` member is not mangled, so its JVM method tells nothing,
  and the modality of the member is the evidence instead in a final class,
  where only an override is open, and a final member is not an override,
  as it is for any internal member when a shrinker, like R8, removed the JVM method of the member, with its bridge,
  or when the JVM methods of the overriding class can be neither read nor reflected.
  This has known limitations:
  - in a class which is not final, a public override of a `@PublishedApi internal` member in a friend module
    is not marked `override`, and does not inherit the default values of its parameters,
    as it cannot be told from a member of the same signature of an unrelated module;
  - in such a class, a member of the same signature as a `@PublishedApi internal` member of an unrelated module of the same name,
    like two modules both compiled with the default `main`, is marked `override`,
    as that module cannot be told from the same one;
  - in a final class, a member of the same signature as a `@PublishedApi internal` member of a supertype,
    or, when shrunk or the JVM methods of the class cannot be read, as any internal member, marked `open` in vain, is marked `override`,
    while its override marked `final override` in vain is not;
  - in a class which is not final, an override in a friend module is not marked
    when a shrinker removed the bridge telling it,
    or when the JVM methods of the overriding class can be neither read nor reflected;
  - a member whose JVM method a shrinker removed, overloading a Java member of the same name,
    or one of a Kotlin supertype without the metadata, is marked `override`,
    as the shrinker might have removed the overridden JVM method as well,
    unless it is a member of a JDK class, like `Throwable.toString()`, which is never shrunk,
    or an override of one, like `toString()` of an application Java exception,
    or the class still declares a JVM method of the same name, and of types of the same simple names,
    which is the JVM method of none of its members, like the one of a `@JvmOverloads` or a `@JvmStatic` function,
    next to which the member is not marked,
    when the class refers to relocated classes, or might, like when a Java member of the same name takes a class of a library,
    unless only the relocation calls for it, and the relocated Kotlin classes that JVM method takes tell, by their own metadata,
    that it is not the JVM method of the member, which is then marked, as in the class which is not relocated;
    with Java classes, or classes which are not found, telling no names, the member stays not marked there.
* The whole classpath visible to the given class loader is scanned on creation, which takes a while,
  so the instance should be created once and reused.
  The scan can be disabled with `KotlinIntrospector(scanEntireClasspath = false)`,
  at the cost of losing the extensions defined in other classes, and the search.
* The library depends on `kotlin-reflect` 2.4.21, also next to Kotlin 2.5:
  the new implementation of `kotlin-reflect` 2.5 describes the members of Java classes differently,
  like a Java override of a Kotlin member taking `T` where kotlinc sees `T!`,
  so some listings of Java classes are wrong with it.
  A build depending on `kotlin-reflect` 2.5 itself, or through another library, resolves it instead of 2.4.21 —
  keep 2.4.21 there for the listings to stay right,
  like by `implementation("org.jetbrains.kotlin:kotlin-reflect") { version { strictly("2.4.21") } }`,
  which downgrades also the `kotlin-reflect` another library requires, so that a library needing 2.5 may break.
* Which extensions a class lists as callable on it is judged after the rules of the type inference of Kotlin language version 2.5, the default of Kotlin 2.5:
  a build compiling with `-language-version 2.4`, or with Kotlin 2.4, infers some calls differently,
  rejecting some extensions of a self-referring bound which the listing shows, like `fun <T : Comparable<T>> Consumer<T>.f()` of a declared `interface Consumer<in T>` on a `Consumer<List<String>>`,
  and accepting a few the listing leaves out.

## License

[GNU Affero General Public License v3.0](LICENSE)

## Development

See [DEVELOPMENT.md](DEVELOPMENT.md) for the documentation conventions,
and for maintenance notes on updating the gradle wrapper and the project dependencies.

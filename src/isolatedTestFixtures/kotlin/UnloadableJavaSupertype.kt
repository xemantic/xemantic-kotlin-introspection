/*
 * xemantic-kotlin-introspection - Kotlin API introspection of the classpath, rendering LLM-friendly signatures
 * Copyright (C) 2026  Kazimierz Pogoda / Xemantic
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.xemantic.kotlin.introspection.isolated

// A member inherited through a Java superclass which tests make unloadable, leaving the class file of Absent out

interface AbsentReachedGreeter {
    fun greet(): String
}

// the Java superclass cannot be loaded, so that the interface it implements is told only by its class file
abstract class AbsentKotlinInterfaceJavaLeaf : AbsentKotlinInterfaceJavaMid()

// A marker interface whose class file tests leave out, so that the class implementing it cannot be loaded,
// or keep, making the class files of the classes named Unloadable… too new to be loaded instead,
// so that all their supertypes are on the classpath (#454)
interface AbsentGreetingMarker

// cannot be loaded, while its public Java superclass, inheriting the members of a package-private one, can
class UnloadableGreeterLeaf : PublicGreeterJavaMid(), AbsentGreetingMarker

// a class whose instance kotlinc calls nothing on, "cannot access 'AbsentGreetingMarker' which is a supertype of …",
// also through its subclass, but what is called on its name, its constructor and its companion object,
// and toString() and hashCode(), as each class of the path to the missing one has a single supertype (#476)
abstract class UnloadableCalledOnName(val size: Int) : AbsentGreetingMarker {
    fun own(): Int = size
    companion object {
        fun create(): Int = 1
    }
}

abstract class UnloadableCalledOnNameSub : UnloadableCalledOnName(1)

// a data class, which overrides toString() and hashCode(), so that kotlinc calls neither on its instance (#476)
data class UnloadableDataCalledOnName(val size: Int) : AbsentGreetingMarker

// a class of two supertypes, whose toString() and hashCode() kotlinc does not call either,
// "cannot access 'AbsentGreetingMarker' which is a supertype of …" (#476)
abstract class UnloadableTwoSupertypesCalledOnName : AbsentGreetingMarker, java.io.Serializable

// An abstract internal member, which a concrete subclass has to implement, of a class which cannot be loaded,
// and of its subclass, which cannot be loaded either, told by the metadata (#390)
abstract class UnloadableInternalAbstractBase : AbsentGreetingMarker {
    internal abstract fun ia(): String
    internal abstract fun implemented(): String
    abstract fun visible(): Int
}

abstract class UnloadableInternalAbstractSub : UnloadableInternalAbstractBase() {
    override fun implemented(): String = ""
}

// a member of a body of a class which can be loaded, declared abstract again by a class which cannot be loaded,
// so that a concrete subclass of another module "inherits invisible abstract member", as kotlinc 2.4.21 tells
abstract class LoadableInternalOpenBase {
    internal open fun ia(): String = ""
}

abstract class UnloadableInternalReabstracting : LoadableInternalOpenBase(), AbsentGreetingMarker {
    internal abstract override fun ia(): String
}

abstract class UnloadableInternalReabstractingSub : UnloadableInternalReabstracting()

// and the other way round, an abstract member given a body by a class which cannot be loaded, implemented then
abstract class LoadableInternalAbstractBase {
    internal abstract fun ia(): String
}

abstract class UnloadableInternalImplementing : LoadableInternalAbstractBase(), AbsentGreetingMarker {
    internal override fun ia(): String = ""
}

abstract class UnloadableInternalImplementingSub : UnloadableInternalImplementing()

// and so a generic one, given a type argument, implemented of another JVM signature, `ia(String)` of `ia(Object)`
abstract class LoadableInternalGenericAbstractBase<T> {
    internal abstract fun ia(t: T): String
}

abstract class UnloadableInternalGenericImplementing : LoadableInternalGenericAbstractBase<String>(), AbsentGreetingMarker {
    internal override fun ia(t: String): String = ""
}

abstract class UnloadableInternalGenericImplementingSub : UnloadableInternalGenericImplementing()

// a generic abstract member declared abstract again by a class which cannot be loaded, told once,
// though of two JVM signatures, `ia(Object)` and `ia(String)`
abstract class UnloadableInternalGenericReabstracting : LoadableInternalGenericAbstractBase<String>(), AbsentGreetingMarker {
    internal abstract override fun ia(t: String): String
}

abstract class UnloadableInternalGenericReabstractingSub : UnloadableInternalGenericReabstracting()

// a generic hidden member of a loadable interface, given a default by an interface which cannot be loaded,
// of another JVM signature, `h(String)` of `h(Object)`, so that kotlinc 2.4.21 compiles a concrete subclass
interface LoadableHiddenGenericFace<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String
}

interface UnloadableHiddenGenericImplementingFace : LoadableHiddenGenericFace<String>, AbsentGreetingMarker {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(t: String): String = ""
}

abstract class UnloadableHiddenGenericImplementedSub : UnloadableHiddenGenericImplementingFace

// a generic hidden member of a body of a loadable superclass, `h(Object)`, implementing the hidden h(t: String) of an interface,
// `h(String)`, in a class which cannot be loaded, its bridge unseen, so that kotlinc 2.4.21 compiles a concrete subclass
abstract class LoadableHiddenGenericOpenBase<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    open fun h(t: T): String = ""
}

abstract class LoadableHiddenGenericOpenMid<T> : LoadableHiddenGenericOpenBase<T>()

interface UnloadableHiddenStringAbstractFace : AbsentGreetingMarker {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: String): String
}

abstract class UnloadableHiddenGenericBodyJoin : LoadableHiddenGenericOpenMid<String>(), UnloadableHiddenStringAbstractFace

// and so a default of a loadable interface, `h(String)`, implementing the generic hidden h(t: T) of another one, `h(Object)`
interface LoadableHiddenGenericAbstractFace<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String
}

interface LoadableHiddenStringDefaultFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: String): String = ""
}

abstract class UnloadableHiddenGenericDefaultJoin : LoadableHiddenGenericAbstractFace<String>, LoadableHiddenStringDefaultFace, AbsentGreetingMarker

// overloads collapsing to one signature, h(t: T) given List<String> and the default h(t: List<String>), merged at a join
// which cannot be loaded, so that kotlinc 2.4.21 compiles a concrete subclass
interface LoadableHiddenCollapsedOverloads<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: List<String>): String = ""
}

abstract class LoadableHiddenCollapsedOverloadsMid : LoadableHiddenCollapsedOverloads<List<String>>

interface LoadableHiddenCollapsedOverloadsSide : LoadableHiddenCollapsedOverloads<List<String>>

abstract class UnloadableHiddenCollapsedOverloadsJoin :
    LoadableHiddenCollapsedOverloadsMid(), LoadableHiddenCollapsedOverloadsSide, AbsentGreetingMarker

// a body of a loadable class overriding one overload, ia(t: X) given String, not implementing the other one, ia(t: String),
// "does not implement abstract base class member", though of the same signature once given String
abstract class LoadableInternalOverloadedBase<T> {
    internal open fun ia(t: T): String = ""
    internal abstract fun ia(t: String): String
}

abstract class LoadableInternalOverloadedMid<X> : LoadableInternalOverloadedBase<X>() {
    internal override fun ia(t: X): String = ""
}

abstract class UnloadableInternalOverloadedSub : LoadableInternalOverloadedMid<String>(), AbsentGreetingMarker

// while a body of a class of no type parameters, ia(t: String), of a class which cannot be loaded, implements both
abstract class UnloadableInternalCollapsedImplementing : LoadableInternalOverloadedBase<String>(), AbsentGreetingMarker {
    internal override fun ia(t: String): String = ""
}

// and the other way round, a hidden default of a loadable interface declared abstract again by an interface which cannot be loaded,
// "is not abstract and does not implement abstract member", as kotlinc 2.4.21 tells
interface LoadableHiddenDefaultFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(): String = ""
}

interface UnloadableHiddenReabstractingFace : LoadableHiddenDefaultFace, AbsentGreetingMarker {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(): String
}

abstract class UnloadableHiddenReabstractedSub : UnloadableHiddenReabstractingFace

// a hidden member of a body of a loadable superclass, which implements the abstract one of an interface which cannot be loaded,
// so that kotlinc compiles a concrete subclass, and the other way round, the default of such an interface next to an abstract one
// of a loadable superclass, which kotlinc demands, "does not implement abstract base class member: fun h(): String"
abstract class LoadableHiddenOpenBase {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    open fun h(): String = ""
}

interface UnloadableHiddenAbstractFace : AbsentGreetingMarker {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(): String
}

abstract class UnloadableHiddenImplementedJoin : LoadableHiddenOpenBase(), UnloadableHiddenAbstractFace

abstract class LoadableHiddenAbstractBase {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    abstract fun h(): String
}

interface UnloadableHiddenDefaultFace : AbsentGreetingMarker {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(): String = ""
}

abstract class UnloadableHiddenAbstractJoin : LoadableHiddenAbstractBase(), UnloadableHiddenDefaultFace

// and of a class exposing an internal interface, which cannot be loaded
internal interface UnloadableExposedFace {
    fun f(): Int
}

@Suppress("EXPOSED_SUPER_INTERFACE")
abstract class UnloadableInternalExposing : UnloadableExposedFace, AbsentGreetingMarker

// A body of a class which cannot be loaded overriding one of the hidden overloads of a loadable interface, h(t: X) given String,
// implementing both where a class joins them with another supertype of the signature, so that kotlinc 2.4.21 compiles
// a concrete subclass (#390)
interface LoadableHiddenAbstractOverloads<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: String): String
}

abstract class UnloadableHiddenOverloadBodyMid<X> : LoadableHiddenAbstractOverloads<X>, AbsentGreetingMarker {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(t: X): String = ""
}

interface LoadableHiddenStringFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: String): String
}

abstract class UnloadableHiddenOverloadBodyJoin : UnloadableHiddenOverloadBodyMid<String>(), LoadableHiddenStringFace

// and so a method of a Java interface of the JVM signature, an abstract one next to a default of h(t: T) given String,
// or a default one next to the abstract overloads, joined by a class which cannot be loaded (#390)
interface LoadableHiddenDefaultOverloads<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String = ""
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: String): String
}

interface UnloadableHiddenDefaultOverloadsMid<X> : LoadableHiddenDefaultOverloads<X>, AbsentGreetingMarker

abstract class UnloadableHiddenDefaultOverloadsJavaJoin : UnloadableHiddenDefaultOverloadsMid<String>, LoadableJavaStringFace

abstract class UnloadableHiddenAbstractOverloadsMid : LoadableHiddenAbstractOverloads<String>, AbsentGreetingMarker

abstract class UnloadableHiddenOverloadsJavaDefaultJoin : UnloadableHiddenAbstractOverloadsMid(), LoadableJavaStringDefaultFace

// and so a default of a Java interface which cannot be loaded, extending a Kotlin interface which cannot be loaded either,
// told by its class file (#390)
interface UnloadableHiddenStringBodyFace : LoadableHiddenAbstractOverloads<String>, AbsentGreetingMarker {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(t: String): String = ""
}

interface LoadableHiddenGenericSide<Y> : LoadableHiddenAbstractOverloads<Y>

abstract class UnloadableJavaFaceJoin : UnloadableJavaStringDefaultFace, LoadableHiddenGenericSide<String>

// a default of a Java interface which cannot be loaded, `h(String)`, overriding a generic hidden member given String, `h(Object)`,
// which javac does not bridge, as the JVM method of a hidden member is synthetic (#390)
abstract class UnloadableJavaDefaultJoin : LoadableHiddenGenericAbstractFace<String>, UnloadableJavaGenericDefaultFace, AbsentGreetingMarker

// and a body of a Kotlin interface which a Java interface which cannot be loaded extends, implementing a hidden member (#390)
interface LoadableHiddenAbstractFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(): String
}

interface LoadableHiddenBodyFace : LoadableHiddenAbstractFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(): String = ""
}

abstract class UnloadableJavaFaceOverBodyJoin : UnloadableJavaFaceOverBody, LoadableHiddenAbstractFace, AbsentGreetingMarker

// a default of a Java interface which cannot be loaded, taking a platform type, `h(java.util.List<String>)`,
// implementing a hidden member taking a mutable one, or a nullable one, `h(String)` of an h(t: String?),
// or of a raw supertype, `h(Object)` of an h(t: T), which the class file does not tell, as kotlinc 2.4.21 compiles a concrete subclass
interface LoadableHiddenMutableListFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: MutableList<String>): String
}

abstract class UnloadableJavaListDefaultSub : UnloadableJavaListDefaultFace

interface LoadableHiddenNullableFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: String?): String
}

abstract class UnloadableJavaNullableDefaultSub : UnloadableJavaNullableDefaultFace

abstract class UnloadableJavaRawDefaultSub : UnloadableJavaRawDefaultFace

// and a Java superclass missing from the classpath, which kotlinc cannot tell either (#390)
abstract class UnloadableOverAbsentJavaSuper : AbsentJavaSuperBase(), LoadableHiddenAbstractFace

// and so a Kotlin interface missing from the classpath, implementing a hidden member (#390)
interface AbsentHiddenBodyFace : LoadableHiddenAbstractFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(): String = ""
}

abstract class UnloadableOverAbsentBodyFace : LoadableHiddenAbstractFace, AbsentHiddenBodyFace

// and an override of a generic hidden member given a platform type by a Java interface, `String!`, as `String?`,
// which the type arguments the Java interface gives do not tell (#390)
abstract class UnloadableNullableOverJavaGiven : LoadableJavaStringGivenFace, AbsentGreetingMarker {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(t: String?): String = ""
}

// A public member of the signature of an internal abstract one of another module, which it does not override,
// of a class which cannot be loaded: kotlinc 2.4.21 tells nothing of the internal member on that classpath,
// only "cannot access 'AbsentGreetingMarker'" (#390)
abstract class UnloadablePlainOverOtherModuleInternal :
    com.xemantic.kotlin.introspection.othermodule.InternalAbstractBase(), AbsentGreetingMarker {
    fun ia(): String = ""
}

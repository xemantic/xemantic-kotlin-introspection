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

package com.xemantic.kotlin.introspection.test

// Members inherited along a chain of superclasses, overridden halfway
open class InheritedBase {
    open fun greet(name: String): String = name
    val baseValue: Int = 42
    protected fun protectedHelper() {}
    internal fun internalHelper() {}
    @Deprecated("Hidden", level = DeprecationLevel.HIDDEN)
    fun hiddenHelper() {}
}

open class InheritedMiddle : InheritedBase() {
    override fun greet(name: String): String = name
}

class InheritedLeaf : InheritedMiddle()

open class OpenInheritedLeaf : InheritedMiddle()

// Members inherited from a generic interface, through a type argument
interface InheritedContainer<T> {
    fun take(): T
    fun put(item: T)
}

abstract class InheritedStringContainer : InheritedContainer<String> {
    override fun put(item: String) {}
}

// Members of a mapped built-in type inherited through a Java superclass
abstract class InheritedJavaList : java.util.AbstractList<String>()

// An interface extending a Java interface only, still a subtype of Any
interface InheritedJavaRunnable : Runnable

// A member of a direct supertype overridden by a subtype of it, reached deeper, through the superclass
interface InheritedShape {
    fun area(): Double
}

interface InheritedSquareShape : InheritedShape {
    override fun area(): Double = 1.0
}

abstract class InheritedSquareBase : InheritedSquareShape

abstract class InheritedSquare : InheritedShape, InheritedSquareBase()

// Overloads of a superclass, one of them overridden by an intermediate class
open class InheritedOverloadBase {
    open fun greet(name: String): String = name
    fun greet(name: String, times: Int): String = name.repeat(times)
}

open class InheritedOverloadMiddle : InheritedOverloadBase() {
    override fun greet(name: String): String = name
}

class InheritedOverloadLeaf : InheritedOverloadMiddle()

// Overloads declared by unrelated supertypes
interface InheritedIntFoo {
    fun foo(x: Int)
}

interface InheritedStringFoo {
    fun foo(x: String)
}

abstract class InheritedBothFoo : InheritedIntFoo, InheritedStringFoo

// A member inherited by a class whose extension of the same name is found as well
open class InheritedWithExtensionBase {
    fun extended(): Int = 0
}

class InheritedWithExtension : InheritedWithExtensionBase()

fun InheritedWithExtension.extended(times: Int): Int = times

// Overloads told apart only by the nullability of their parameter types
open class InheritedNullableOverloadBase {
    open fun f(x: Int) {}
    fun f(x: Int?) {}
}

class InheritedNullableOverloadLeaf : InheritedNullableOverloadBase()

open class InheritedNullableOverloadMiddle : InheritedNullableOverloadBase() {
    override fun f(x: Int) {}
}

class InheritedNullableOverloadMiddleLeaf : InheritedNullableOverloadMiddle()

// An overload declared with a type parameter named like the one of the supertype, which it does not override
open class InheritedNumberHolder<T : Number> {
    fun h(x: T) {}
}

class InheritedAnyHolder<T> : InheritedNumberHolder<Int>() {
    fun h(x: T) {}
}

// The members inherited by a sealed interface, with an open subclass, or without one
interface SealedInheritedBase {
    fun f() {}
}

sealed interface OpenSealedInheriting : SealedInheritedBase

open class OpenSealedInheritingImpl : OpenSealedInheriting

sealed interface ClosedSealedInheriting : SealedInheritedBase

class ClosedSealedInheritingImpl : ClosedSealedInheriting

// A member of Any inherited by a sealed class with an open subclass, which the user code can override
sealed class OpenSealedInheritingClass {
    open class Sub : OpenSealedInheritingClass()
}

// The members of Any inherited by a sealed interface without an open subclass
sealed interface SealedAnyInheriting {
    fun g(): Int = 1
}

class SealedAnyInheritingImpl : SealedAnyInheriting

// Overrides of JVM-only members of built-in types, taking platform types, like PrintStream! and Consumer<in T!>!
class InheritedJvmOverridingException : Exception() {
    override fun printStackTrace(s: java.io.PrintStream) {}
    override fun initCause(cause: Throwable?): Throwable = this
}

class InheritedJvmException : Exception()

// The class and its companion object both inheriting addSuppressed, which Throwable.addSuppressed hides on both
class InheritedJvmCompanionException : Exception() {
    companion object : Exception()
}

class InheritedJvmOverridingIterable : Iterable<String> {
    override fun iterator(): Iterator<String> = emptyList<String>().iterator()
    override fun forEach(action: java.util.function.Consumer<in String>) {}
}

abstract class InheritedJvmOverridingList : java.util.AbstractList<String>() {
    override fun forEach(action: java.util.function.Consumer<in String>?) {}
}

// The same overrides declared by an intermediate class
open class InheritedJvmOverridingBaseException : Exception() {
    override fun printStackTrace(s: java.io.PrintStream) {}
}

class InheritedJvmOverridingLeafException : InheritedJvmOverridingBaseException()

open class InheritedJvmOverridingBaseIterable : Iterable<String> {
    override fun iterator(): Iterator<String> = emptyList<String>().iterator()
    override fun forEach(action: java.util.function.Consumer<in String>) {}
}

class InheritedJvmOverridingLeafIterable : InheritedJvmOverridingBaseIterable()

// A member with a body of an interface, inherited by a final class
interface InheritedDefaultGreeter {
    fun hello(): String = "hello"
}

class InheritedDefaultGreeterImpl : InheritedDefaultGreeter

// Members of the same JVM signature of unrelated supertypes, one declared with the type parameter of its interface
interface InheritedGenericConsumer<T> {
    fun accept(x: T)
}

interface InheritedStringConsumer {
    fun accept(x: String)
}

abstract class InheritedBothConsumer : InheritedGenericConsumer<String>, InheritedStringConsumer

// Members of the same signature of unrelated supertypes, whose return types are related only through the Java mapping
interface InheritedJavaListReturn {
    fun items(): java.util.ArrayList<String>
}

interface InheritedMutableListReturn {
    fun items(): MutableList<String>
}

abstract class InheritedBothListReturn : InheritedJavaListReturn, InheritedMutableListReturn

// Overloads of an inner class told apart only by the bounded type parameters of its outer class
class InheritedOuter<T : Number, U : CharSequence> {

    open inner class Base {
        open fun f(x: T) {}
        fun f(x: U) {}
    }

    open inner class Middle : Base() {
        override fun f(x: T) {}
    }

    inner class Leaf : Middle()

}

// A member inherited through a chain of generic supertypes, the type argument given at the bottom
abstract class InheritedContainerOf<E> : InheritedContainer<List<E>>

abstract class InheritedIntListContainer : InheritedContainerOf<Int>()

// Methods declared only by a Java superclass
class InheritedJavaArrayList : java.util.ArrayList<String>()

class InheritedJavaHashMap : java.util.HashMap<String, Int>()

class InheritedGenericJavaHashMap<V> : java.util.HashMap<String, V>()

class InheritedNullableJavaHashMap : java.util.HashMap<String?, Int?>()

class InheritedJavaStringKeyMap<V> : com.xemantic.kotlin.introspection.test.other.JavaStringKeyMap<V>()

class InheritedJavaListValueMap<T> : com.xemantic.kotlin.introspection.test.other.JavaListValueMap<T>()

class InheritedJavaListKeyMap<T, V> : com.xemantic.kotlin.introspection.test.other.JavaListKeyMap<T, V>()

class InheritedJavaTypeVariableKeyMap<K : CharSequence, V> : com.xemantic.kotlin.introspection.test.other.JavaTypeVariableKeyMap<K, V>()

class InheritedJavaSelfKeyMap<V : Comparable<V>> : com.xemantic.kotlin.introspection.test.other.JavaSelfKeyMap<V>()

class InheritedJavaRawMap : com.xemantic.kotlin.introspection.test.other.JavaRawMap()

class InheritedJavaFirstList<E> : com.xemantic.kotlin.introspection.test.other.JavaFirstList<E>()

class InheritedJavaComparableFirstList<E : Comparable<E>> : com.xemantic.kotlin.introspection.test.other.JavaComparableFirstList<E>()

class InheritedJavaStringFirstList : com.xemantic.kotlin.introspection.test.other.JavaStringFirstList()

class InheritedJavaOverridingList<E> : com.xemantic.kotlin.introspection.test.other.JavaOverridingList<E>()

class InheritedJavaOverridingMap<K, V> : com.xemantic.kotlin.introspection.test.other.JavaOverridingMap<K, V>()

class InheritedJavaComparableBox : com.xemantic.kotlin.introspection.test.other.JavaComparableBox()

abstract class InheritedJavaAddFirstHolder : com.xemantic.kotlin.introspection.test.other.JavaAddFirstHolder()

class InheritedJavaVector : java.util.Vector<String>()

class InheritedJavaLinkedList : java.util.LinkedList<String>()

class InheritedJavaAtomicReference : java.util.concurrent.atomic.AtomicReference<String>()

abstract class InheritedKotlinContainsList : java.util.AbstractList<String>() {
    override fun contains(element: String): Boolean = false
}

abstract class InheritedKotlinContainsListSub : InheritedKotlinContainsList()

abstract class InheritedJavaCollectionDiamond : java.util.AbstractList<String>(), Collection<String>

open class OverridingJavaComparableFirstList<E : Comparable<E>> :
    com.xemantic.kotlin.introspection.test.other.JavaComparableFirstList<E>() {
    override fun addFirst(element: E?) {}
}

class OverridingJavaComparableFirstListSub : OverridingJavaComparableFirstList<String>()

abstract class InheritedNullableContainsList : java.util.AbstractList<String>() {
    override fun contains(element: String?): Boolean = true
}

interface MergedComputeIfAbsent : MutableMap<String, String> {
    override fun computeIfAbsent(key: String, mappingFunction: java.util.function.Function<in String, out String>): String
}

abstract class MergedJavaComputeIfAbsentJoin :
    com.xemantic.kotlin.introspection.test.other.JavaComputingMap<String, String>(), MergedComputeIfAbsent

interface PrimitivePut {
    fun put(key: Int): String
}

abstract class BoxedJavaPutJoin : com.xemantic.kotlin.introspection.test.other.JavaBoxedPut(), PrimitivePut

abstract class GenericBoxedJavaPutJoin : com.xemantic.kotlin.introspection.test.other.JavaIntegerPut(), PrimitivePut

abstract class NotNullBoxedJavaPutJoin : com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPut(), PrimitivePut

// but a member of context parameters is of another signature, so neither is told by its JVM signature (#390)
interface ContextPrimitivePut {
    context(c: String)
    fun put(key: Int): String
}

abstract class NotNullBoxedJavaPutContextJoin : com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPut(), ContextPrimitivePut

abstract class PrimitiveBoxedJavaPutJoin : com.xemantic.kotlin.introspection.test.other.JavaPrimitivePut(), com.xemantic.kotlin.introspection.test.other.JavaBoxedPutInterface

interface GenericPut<T> {
    fun put(t: T): String
}

interface GenericPrimitivePutJoin : GenericPut<Int>, PrimitivePut

abstract class PrimitiveJavaGenericPutJoin : com.xemantic.kotlin.introspection.test.other.JavaPrimitivePut(), GenericPut<Int>

abstract class BoxedJavaGenericPutJoin : com.xemantic.kotlin.introspection.test.other.JavaBoxedPut(), GenericPut<Int>

abstract class NotNullBoxedJavaGenericPutJoin : com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPut(), GenericPut<Int>

abstract class NotNullBoxedJavaPrimitiveGenericPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPut(), PrimitivePut, GenericPut<Int>

interface UIntPut {
    fun put(key: UInt): String
}

interface GenericUIntPutJoin : GenericPut<UInt>, UIntPut

interface SuspendGenericPut<T> {
    suspend fun put(t: T): String
}

interface SuspendPrimitivePut {
    suspend fun put(key: Int): String
}

interface SuspendGenericPrimitivePutJoin : SuspendGenericPut<Int>, SuspendPrimitivePut

interface VarargGenericPut<T> {
    fun put(vararg t: T): String
}

interface VarargPrimitivePut {
    fun put(vararg key: Int): String
}

// put(vararg t: Int) of VarargGenericPut<Int> takes Array<out Int>, the one of VarargPrimitivePut IntArray
interface VarargGenericPrimitivePutJoin : VarargGenericPut<Int>, VarargPrimitivePut

interface PrimitivePutIfAbsentMap : MutableMap<Int, String>, com.xemantic.kotlin.introspection.test.other.JavaPrimitivePutIfAbsent

interface PrimitiveKeyMapMembers {
    fun computeIfAbsent(key: Int, mappingFunction: java.util.function.Function<in Int, out String>): String
    fun putIfAbsent(key: Int, value: String): String?
    fun getOrDefault(key: Int, defaultValue: String): String
    fun remove(key: Int, value: String): Boolean
}

abstract class PrimitiveKeyMapJoin : MutableMap<Int, String>, PrimitiveKeyMapMembers

interface StringKeyMapMembers {
    fun computeIfAbsent(key: String, mappingFunction: java.util.function.Function<in String, out String>): String
    fun putIfAbsent(key: String, value: String): String?
}

abstract class StringKeyMapJoin : MutableMap<String, String>, StringKeyMapMembers

interface GenericMapMembers<K, V> {
    fun putIfAbsent(key: K, value: V): V?
}

abstract class GenericMapJoin : MutableMap<Int, String>, GenericMapMembers<Int, String>

abstract class GenericHashMapJoin : java.util.HashMap<Int, String>(), GenericMapMembers<Int, String>

// the getOrDefault and remove of java.util.HashMap are Java methods taking Object, apart from the ones taking int
abstract class PrimitiveKeyHashMapJoin : java.util.HashMap<Int, String>(), PrimitiveKeyMapMembers

abstract class PrimitiveAndBoxedJavaPut : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveAndBoxedPut()

abstract class BoxedJavaPutBelowPrimitive : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelow()

abstract class NotNullBoxedJavaPutBelowPrimitive : com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutBelow()

interface DefaultedPrimitivePut {
    fun put(key: Int = 0): String
}

abstract class BoxedJavaPutInterfaceImplementation : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutInterfaceImplementation()

interface PrimitivePairPut {
    fun put(a: Int, b: Int): String
}

abstract class BoxedPairJavaPut : com.xemantic.kotlin.introspection.test.other.JavaBoxedPairPut()

abstract class MixedPairJavaPut : com.xemantic.kotlin.introspection.test.other.JavaMixedPairPut()

interface PrimitivePutRedeclaring : PrimitivePut

abstract class BoxedJavaPutBelowInterface : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowInterface()

// the put(T) of JavaGenericPut<Integer> implements the put(t: T) of GenericPut<Int>, not the put(key: Int) of PrimitivePut,
// though the two Kotlin members alone are merged
abstract class GenericBoxedJavaPrimitiveGenericPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerPut(), PrimitivePut, GenericPut<Int>

interface MixedNullabilityTaker {
    fun take(first: String, second: String?): String
}

interface NotNullableTaker {
    fun take(first: String, second: String): String
}

abstract class MixedNullabilityJavaTakerJoin : com.xemantic.kotlin.introspection.test.other.JavaTwoStringTaker(), MixedNullabilityTaker

abstract class NotNullableJavaTakerJoin : com.xemantic.kotlin.introspection.test.other.JavaTwoStringTaker(), NotNullableTaker

interface NullableElementListTaker {
    fun take(list: List<String?>): String
}

abstract class NullableElementListJavaTakerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringListTaker(), NullableElementListTaker

interface OutProjectedMutableListTaker {
    fun take(list: MutableList<out Int>): String
}

abstract class OutProjectedMutableListJavaTakerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaExtendsIntegerListTaker(), OutProjectedMutableListTaker

interface PrimitiveTriplePut {
    fun put(a: Int, b: String, c: Int): String
}

abstract class BoxedTripleJavaPut : com.xemantic.kotlin.introspection.test.other.JavaBoxedTriplePut()

interface NullableLastTriplePut {
    fun put(a: Int, b: Int, c: Int?): String
}

abstract class BoxedNullableLastTripleJavaPut : com.xemantic.kotlin.introspection.test.other.JavaBoxedNullableLastTriplePut()

abstract class GenericJavaPutImplementation : com.xemantic.kotlin.introspection.test.other.JavaGenericPutImplementation()

abstract class GenericAndPrimitiveJavaPutImplementation :
    com.xemantic.kotlin.introspection.test.other.JavaGenericAndPrimitivePutImplementation()

abstract class PrimitiveAndNotNullBoxedJavaPut : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveAndNotNullBoxedPut()

abstract class NotNullBoxedJavaPutOverPrimitive : com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutOverPrimitive()

// the put(T) of JavaGenericPut, overridden by the put(Integer) of JavaIntegerPutOverride, never implements the put(t: T) of GenericPut<Int>
abstract class GenericOverridingGenericBoxedJavaPutJoin :
    GenericPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaIntegerPutOverride()

// the put(int) of the Java class implements the put(key: Int) of PrimitivePut, called in place of its put(@NotNull Integer)
abstract class PrimitiveAndNotNullBoxedJavaPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaPrimitiveAndNotNullBoxedPut(), PrimitivePut

abstract class NotNullBoxedJavaOverPrimitiveGenericPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutOverPrimitive(), GenericPut<Int>

interface ManyCollectionsTaker {
    fun take(
        first: MutableMap<MutableList<String>, MutableList<String>>,
        second: MutableMap<MutableList<String>, MutableList<String>>,
        third: MutableList<String>
    ): String
}

abstract class ManyCollectionsJavaTakerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaManyCollectionsTaker(), ManyCollectionsTaker

interface IntCollectionAdder {
    fun addAll2(c: Collection<Int>): Boolean
}

// the compiler picks the addAll2 of the first supertype, as both return Boolean: the Java one, so that addAll2(null) compiles
abstract class ExtendsIntegerJavaCollectionAdderJoin :
    com.xemantic.kotlin.introspection.test.other.JavaExtendsIntegerCollectionAdder(), IntCollectionAdder

// and the Kotlin one, so that addAll2(null) does not compile
abstract class CollectionAdderExtendsIntegerJavaJoin :
    IntCollectionAdder, com.xemantic.kotlin.introspection.test.other.JavaExtendsIntegerCollectionAdder()

interface StringAcceptor {
    fun accept(s: String)
}

// the compiler picks the accept(String) of the Java class, declared first, taking String!, so that accept(null) compiles
abstract class StringJavaAcceptorJoin : com.xemantic.kotlin.introspection.test.other.JavaStringAcceptor(), StringAcceptor

// K2 picks the accept(String) of the Java interface, declared first, taking String!, of the members of the same return type,
// over the accept of Consumer<String?>, so that a subclass merges the three with the accept(s: String) of a body
// of its superclass, and accept(null) does not compile there (#374)
interface JavaStringAcceptorInterfaceNullableConsumerStringAcceptorJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringAcceptorInterface, java.util.function.Consumer<String?>, StringAcceptor

abstract class OpenStringAcceptor {
    open fun accept(s: String) {}
}

abstract class OpenStringAcceptorJavaStringAcceptorInterfaceNullableConsumerStringAcceptorJoin :
    OpenStringAcceptor(), JavaStringAcceptorInterfaceNullableConsumerStringAcceptorJoin

// and so does a subclass of the join, inheriting the member the join picks
abstract class StringJavaAcceptorJoinSubclass : StringJavaAcceptorJoin()

// also through a Java subclass of the join, which joins nothing itself
abstract class InheritedJavaStringJavaAcceptorJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaStringJavaAcceptorJoinSubclass()

// also when it implements an unrelated interface, contributing no accept
abstract class InheritedJavaStringJavaAcceptorJoinRunnableSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaStringJavaAcceptorJoinRunnableSubclass()

// the compiler picks the accept(String) of the Java interface, declared first, alike
interface StringJavaAcceptorInterfaceJoinFace : com.xemantic.kotlin.introspection.test.other.JavaStringAcceptorInterface, StringAcceptor

// also through a Java interface extending the join, and an unrelated interface, which joins nothing itself
abstract class InheritedJavaStringAcceptorInterfaceJoinSerializable :
    com.xemantic.kotlin.introspection.test.other.JavaStringAcceptorInterfaceJoinSerializable

// while the accept(s: String) of the Kotlin interface, declared first, is inherited as declared, also by a subclass of the join
abstract class StringAcceptorJavaJoin : StringAcceptor, com.xemantic.kotlin.introspection.test.other.JavaStringAcceptor()

abstract class StringAcceptorJavaJoinSubclass : StringAcceptorJavaJoin()

// the compiler picks the accept(String) of a Java interface declared first alike
abstract class StringJavaAcceptorInterfaceJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringAcceptorInterface, StringAcceptor

abstract class StringAcceptorJavaInterfaceJoin :
    StringAcceptor, com.xemantic.kotlin.introspection.test.other.JavaStringAcceptorInterface

// a Java interface, or class, joining them inherits the types of the Kotlin member, whatever the order of its supertypes,
// and so do its Kotlin subclasses, so that accept(null) does not compile
abstract class InheritedJavaJoinedStringAcceptorInterface :
    com.xemantic.kotlin.introspection.test.other.JavaJoinedStringAcceptorInterface

abstract class InheritedJavaJoinedStringAcceptor : com.xemantic.kotlin.introspection.test.other.JavaJoinedStringAcceptor()

abstract class InheritedJavaJoinedStringAcceptorSubclass : InheritedJavaJoinedStringAcceptor()

interface GenericAcceptor<T> {
    fun accept(t: T)
    fun put2(t: T, tag: String): String
}

interface StringTagPut {
    fun put2(key: String, tag: String): String
}

// the compiler picks the methods of the Java class, declared first, implementing the ones of GenericAcceptor<String>,
// of their types, String! where they take T, so that accept(null) and put2(null, "") compile, unlike put2("", null)
abstract class StringGenericJavaAcceptorJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringGenericAcceptor(), StringAcceptor, StringTagPut

// the parameter names tell the member the compiler picks of the ones merged of the same types: the one contributed first,
// depth-first in the order of the direct supertypes, the take(root: String) of NamedRootTaker through NamedMidTaker
interface NamedRootTaker {
    fun take(root: String): String
}

interface NamedMidTaker : NamedRootTaker

interface NamedOtherTaker {
    fun take(other: String): String
}

abstract class NamedMidOtherTakerJoin : NamedMidTaker, NamedOtherTaker

interface IndexGetter {
    fun get(index: Int): String
}

// the get(index: Int) of List, contributed first, returns String! through the Java subclass of java.util.AbstractList,
// so that the compiler picks the one of IndexGetter, returning String, which is no operator, so that x[0] does not compile,
// still abstract, as java.util.AbstractList does not implement get
abstract class IndexGetterJavaListJoin : com.xemantic.kotlin.introspection.test.other.JavaAddFirstHolder(), IndexGetter

// the type parameter of the interface numbers the ones of its members apart from the ones of the Java methods
interface GenericMethodTaker<E> {
    fun <T> take2(value: T, type: Class<T>)
    fun <X : CharSequence, Y> pair(first: X, second: Y)
}

abstract class GenericMethodJavaTakerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaGenericMethodTaker(), GenericMethodTaker<String>

abstract class GenericMethodJavaTakerParameterJoin<Q> :
    com.xemantic.kotlin.introspection.test.other.JavaGenericMethodTaker(), GenericMethodTaker<Q>

interface IntGenericPutRedeclaring : GenericPut<Int> {
    override fun put(t: Int): String
}

abstract class RedeclaredGenericJavaPut : com.xemantic.kotlin.introspection.test.other.JavaRedeclaredGenericPutImplementation()

abstract class NullablePrimitiveRedeclaredGenericJavaPutJoin :
    NullablePrimitivePut, com.xemantic.kotlin.introspection.test.other.JavaRedeclaredGenericPutImplementation()

interface MutableListPut {
    fun put(list: MutableList<String>): String
}

// the List<String> given for the T of put(T) is no (Mutable)List<String!>!, so that the two are not merged
abstract class StringListGenericJavaMutableListPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaGenericPut<List<String>>(), MutableListPut

interface GenericGetOrDefault<K, V> {
    fun getOrDefault(key: K, defaultValue: V): V
}

// java.util.TreeMap inherits the default getOrDefault of java.util.Map, which implements the one of GenericGetOrDefault
abstract class GenericGetOrDefaultTreeMapJoin : java.util.TreeMap<String, String>(), GenericGetOrDefault<String, String>

interface PrimitiveCompareTo {
    fun compareTo(other: Int): Int
}

abstract class BoxedJavaComparablePrimitiveJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerComparable(), PrimitiveCompareTo

abstract class IndexedAddAllJavaListJoin : com.xemantic.kotlin.introspection.test.other.JavaIndexedAddAll(), MutableList<Int>

interface NullablePrimitivePut {
    fun put(key: Int?): String
}

// the put(int) of JavaPrimitivePut is another JVM method than put(Integer), which a concrete subclass still has to implement
abstract class PrimitiveJavaNullablePutJoin : com.xemantic.kotlin.introspection.test.other.JavaPrimitivePut(), NullablePrimitivePut

abstract class PrimitiveJavaGenericNullablePutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaPrimitivePut(), GenericPut<Int>, NullablePrimitivePut

// the put(t: T) of GenericPut<Int?> takes Int?, which the put(int) of JavaPrimitivePut never implements
abstract class PrimitiveJavaNullableGenericPutJoin : com.xemantic.kotlin.introspection.test.other.JavaPrimitivePut(), GenericPut<Int?>

interface IntPut : GenericPut<Int>

interface StringPut : GenericPut<String>

interface BoundedPut<T : Number> {
    fun put(t: T): String
}

interface MidPut<T> : GenericPut<T>

abstract class BoxedJavaIntPutImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedIntPut()

abstract class PrimitiveJavaIntPutImpl : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveIntPut()

abstract class EmptyJavaStringPutImpl : com.xemantic.kotlin.introspection.test.other.JavaEmptyStringPut()

abstract class PrimitiveJavaIntegerPutImpl : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveIntegerPut()

abstract class PrimitiveJavaIntegerPutInterfaceImpl :
    com.xemantic.kotlin.introspection.test.other.JavaPrimitiveIntegerPutInterfaceImplementation()

abstract class PrimitiveJavaIntegerBoundedPutImpl : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveIntegerBoundedPut()

abstract class PrimitiveJavaLongPutImpl : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveLongPut()

abstract class PrimitiveJavaIntegerMidPutImpl : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveIntegerMidPut()

abstract class PrimitiveAndBoxedJavaIntPutImpl : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveAndBoxedIntPut()

abstract class PrimitiveJavaIntPutOverBoxedImpl : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveIntPutOverBoxed()

abstract class BoxedJavaIntPutOverPrimitiveImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedIntPutOverPrimitive()

// the put(Integer) of JavaBoxedPut is merged with the put(t: T) of GenericPut, given Integer by the Java interface, both taking Int!
abstract class BoxedJavaIntegerPutInterfaceJoin : com.xemantic.kotlin.introspection.test.other.JavaBoxedPut(), com.xemantic.kotlin.introspection.test.other.JavaIntegerPutInterface

abstract class NotNullBoxedJavaIntegerPutInterfaceJoin : com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPut(), com.xemantic.kotlin.introspection.test.other.JavaIntegerPutInterface

abstract class BoxedJavaIntegerAndIntPutImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedIntegerAndIntPut()

abstract class PrimitiveJavaNotNullIntegerPutImpl : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveNotNullIntegerPut()

// the put(Integer) of the Java class overrides the put(t: T) of GenericPut, given Integer annotated not null, taking Int
abstract class BoxedJavaNotNullIntegerPutImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedNotNullIntegerPut()

class BoxedJavaNotNullIntegerPutConcrete : BoxedJavaNotNullIntegerPutImpl()

fun BoxedJavaNotNullIntegerPutImpl.putNamed(): String = put(t = 1)

// the put(Integer) of JavaBoxedPut is merged with the put(t: T) of GenericPut, given Integer annotated not null, taking Int
abstract class BoxedJavaNotNullIntegerPutInterfaceJoin : com.xemantic.kotlin.introspection.test.other.JavaBoxedPut(), com.xemantic.kotlin.introspection.test.other.JavaNotNullIntegerPutInterface

interface Put2<K, V> {
    fun put(k: K, v: V): String
}

interface MidPut2<T> : Put2<Int, T>

abstract class BoxedJavaMidPut2Impl : com.xemantic.kotlin.introspection.test.other.JavaBoxedMidPut2()

abstract class BoxedJavaIntAndIntegerPutImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedIntAndIntegerPut()

abstract class BoxedJavaIntPutOverIntegerBaseImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedIntPutOverIntegerBase()

// the put(@Nullable Integer) of the Java class takes Int?, the put(t: T) of GenericPut, given Integer annotated not null, takes Int
abstract class NullableBoxedJavaNotNullIntegerPutInterfaceJoin : com.xemantic.kotlin.introspection.test.other.JavaNullableBoxedPut(), com.xemantic.kotlin.introspection.test.other.JavaNotNullIntegerPutInterface

// K2 walks the supertypes of a Kotlin class in the order it names them, the interface before the superclass here
abstract class IntPutBeforeJavaIntegerPutBase : IntPut, com.xemantic.kotlin.introspection.test.other.JavaIntegerPutBase()

abstract class JavaIntegerPutBaseBeforeIntPut : com.xemantic.kotlin.introspection.test.other.JavaIntegerPutBase(), IntPut

abstract class BoxedJavaPutOverIntPutBeforeIntegerBaseImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverIntPutBeforeIntegerBase()

abstract class BoxedJavaPutOverIntegerBaseBeforeIntPutImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverIntegerBaseBeforeIntPut()

abstract class IntArrayList : ArrayList<Int>()

abstract class BoxedJavaIntArrayListImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedIntArrayList()

abstract class IntMutableList : AbstractMutableList<Int>()

abstract class BoxedJavaIntMutableListImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedIntMutableList()

abstract class GenericPutImplementation<T> : GenericPut<T> {
    override fun put(t: T): String = ""
}

// the compiler picks the put(t: T) of GenericPutImplementation, given Integer by its Java subclass, taking Int!,
// contributed first, though PrimitivePut is reached first, so that put(null) compiles
abstract class IntegerJavaGenericPutImplementationPrimitivePutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerGenericPutImplementation(), PrimitivePut

// the put(int) of the Java interface is another JVM method than the put(t: T) of GenericPut, which it does not override,
// so that the compiler picks the put(t: T) of GenericPut<Int>, declared first, though the Java interface is a subtype of it
abstract class GenericPutPrimitiveJavaPutInterfaceJoin :
    GenericPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaPrimitiveIntegerPutInterfaceOverload

// and the abstract put(t: T) of GenericPut, given Integer by the Java interface
abstract class IntegerJavaPutInterfacePrimitivePutJoin : com.xemantic.kotlin.introspection.test.other.JavaIntegerPutInterface, PrimitivePut

interface FunctionTaker {
    fun take(function: (String) -> Int): String
}

abstract class ProjectedFunctionJavaTakerJoin : com.xemantic.kotlin.introspection.test.other.JavaProjectedFunctionTaker(), FunctionTaker

abstract class BoxedJavaListJoin : com.xemantic.kotlin.introspection.test.other.JavaBoxedMembers(), List<String>

abstract class BoxedJavaComparableJoin : com.xemantic.kotlin.introspection.test.other.JavaBoxedMembers(), Comparable<Int>

abstract class BoxedJavaMutableCollectionJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedMembers(), MutableCollection<Int>

abstract class PrimitiveJavaListJoin : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveGet(), List<String>

interface PrimitiveArrayPut {
    fun put(array: IntArray): String
}

interface BoxedArrayPut {
    fun put(array: Array<Int>): String
}

interface GenericArrayPut<T> {
    fun put(array: Array<T>): String
}

interface PrimitiveArrayArrayPut {
    fun put(array: Array<IntArray>): String
}

abstract class PrimitiveArrayJavaPutJoin : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveArrayPut(), PrimitiveArrayPut

abstract class BoxedArrayJavaPutJoin : com.xemantic.kotlin.introspection.test.other.JavaBoxedArrayPut(), BoxedArrayPut

abstract class PrimitiveArrayJavaGenericPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaPrimitiveArrayPut(), GenericArrayPut<Int>

interface GenericBoxedArrayPutJoin : GenericArrayPut<Int>, BoxedArrayPut

interface GenericPrimitiveArrayArrayPutJoin : PrimitiveArrayArrayPut, GenericArrayPut<IntArray>

class InheritedFromJava : com.xemantic.kotlin.introspection.test.other.JavaInheritedMid<String>()

open class OpenInheritedFromJava : com.xemantic.kotlin.introspection.test.other.JavaInheritedMid<String>()

open class OpenInheritedJavaArrayList : java.util.ArrayList<String>()

// A Java method declaring a type parameter named like the type parameter of the inheriting class given for its class
class InheritedFuture<U> : java.util.concurrent.CompletableFuture<U>()

// A member declaring a type parameter named like the type parameter of the inheriting class given for its class
open class InheritedBox<E> {
    fun <T> map(transform: (E) -> T): InheritedBox<T> = TODO()
}

class InheritedRenamingBox<T> : InheritedBox<T>()

// A Kotlin member taking a nullable parameter, overridden by a Java class
interface InheritedNullableTaker {
    fun take(x: String?)
}

class InheritedFromNullableTaker : com.xemantic.kotlin.introspection.test.other.JavaNullableTaker()

// A Kotlin member implemented by a Java class, implementing the abstract method of its Java superclass too
interface InheritedGreeter {
    fun greet(): String
}

class InheritedFromJavaGreeter : com.xemantic.kotlin.introspection.test.other.JavaGreeterMid()

// A public method of a package-private Java class, bridged by its public Java subclass
class InheritedThroughPublicJavaMid : com.xemantic.kotlin.introspection.test.other.JavaPublicGreeterMid()

// Methods of a Java superclass, java.util.Dictionary, overridden by its Java subclass, mapped to members of Map
class InheritedHashtable<K : Any, V : Any> : java.util.Hashtable<K, V>()

// A Java override of reversed() of List since JDK 21, which Kotlin hides, with a more specific return type
class InheritedLinkedList<E> : java.util.LinkedList<E>()

// A Java superclass whose members kotlin-reflect cannot describe since JDK 21, failing on its inherited clone()
class InheritedLinkedHashSet<E> : java.util.LinkedHashSet<E>()

// Abstract members of kotlin.Number implemented by a Java superclass, java.util.concurrent.atomic.AtomicInteger,
// but toByte() and toShort(), mapped to the methods of java.lang.Number, which Kotlin sees as abstract
abstract class InheritedAtomicInteger : java.util.concurrent.atomic.AtomicInteger()

// Methods of a Java superclass merged with the members of the same signatures of a Kotlin interface
interface InheritedTaker {
    fun take(x: String)
    fun mixed(a: Any, b: String?)
}

class InheritedFromJavaTakeBase : com.xemantic.kotlin.introspection.test.other.JavaTakeBase(), InheritedTaker

// An abstract member of kotlin.Number implemented by a Java class, and declared abstract again by its Java subclass
abstract class InheritedReabstractedNumber : com.xemantic.kotlin.introspection.test.other.JavaReabstractedNumberMid()

// A public method of a public Java class nested in a package-private one, inherited through its public Java subclass
class InheritedThroughPublicNestedJavaMid : com.xemantic.kotlin.introspection.test.other.JavaPublicNestedGreeterMid()

// Concrete members of kotlin.Any declared abstract again by a Java superclass, java.security.Permission
abstract class InheritedPermission : java.security.Permission("permission")

// A concrete member of a Kotlin class declared abstract again by its Java subclass
open class ConcreteKotlinBase {
    open fun value(): Int = 1
}

abstract class InheritedReabstractedKotlinMember : com.xemantic.kotlin.introspection.test.other.JavaReabstractedKotlinMember()

// A nullable return type of a Kotlin member implemented by a Java method returning a platform type,
// which inherits the nullability, so that the Java method is not more specific
interface NullableReturnKotlinBase {
    fun name(): String?
}

abstract class InheritedNullableReturnImplementation :
    com.xemantic.kotlin.introspection.test.other.JavaNullableReturnImplementation()

// Members of Kotlin interfaces implemented by a Java superclass, java.util.ArrayList, inherited by an abstract class
abstract class AbstractInheritedJavaArrayList : java.util.ArrayList<String>()

// An abstract property of a Kotlin class implemented by the getter of its Java subclass
abstract class AbstractNamed {
    abstract val name: String
}

abstract class InheritedJavaNamed : com.xemantic.kotlin.introspection.test.other.JavaNamed()

// Members of Java superclasses whose return types the compiler enhances as nullable
class InheritedLinkedHashMap<K, V> : java.util.LinkedHashMap<K, V>()

class InheritedWeakReference(referent: String) : java.lang.ref.WeakReference<String>(referent)

class InheritedCovariantWeakReference(referent: String) :
    com.xemantic.kotlin.introspection.test.other.JavaStringWeakReference(referent)

// A Java interface declaring equals abstract again, which the implementation of kotlin.Any still implements
abstract class InheritedJavaComparator : java.util.Comparator<String>

// A Java interface of a mapped type named as a supertype, whose own members kotlin-reflect cannot describe,
// as it describes the read-only built-in type, ListIterator, instead, so that they are converted from the Java reflection
abstract class JavaListIteratorSubclass : java.util.ListIterator<String>

abstract class JavaMapEntrySubclass : java.util.Map.Entry<String, Int>

// Mapped Java interfaces named as supertypes, which Kotlin sees as Java ones, like java.util.Collection,
// or as their built-in types, like java.util.List, see JAVA_VIEWED_BUILTIN_INTERFACES
abstract class JavaCollectionSubclass : java.util.Collection<String>

abstract class JavaListSubclass : java.util.List<String>

// A Java superclass whose members kotlin-reflect cannot describe, failing on all of them at once,
// so that they are converted from the Java reflection
abstract class InheritedJavaUndescribable : com.xemantic.kotlin.introspection.test.other.JavaUndescribableBase<String>()

// A member of a Java superclass whose members kotlin-reflect cannot describe since JDK 21, hidden by another supertype,
// which the compiler does not pick, as the getFirst() of java.util.LinkedHashSet, of the first supertype, returns String too
interface HiddenFirst {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun getFirst(): String
}

abstract class InheritedLinkedHashSetHidingFirst : java.util.LinkedHashSet<String>(), HiddenFirst

// The invoke operator of a function type, and of a suspend one, named as a supertype
abstract class InheritedFunctionType : (Int) -> String

abstract class InheritedSuspendFunctionType : suspend (Int) -> String

// JDK members inherited through a Java subclass of java.util.ArrayDeque, merged as through the JDK class itself
abstract class InheritedJavaInheritingDeque : com.xemantic.kotlin.introspection.test.other.JavaInheritingDeque()

// A Java override of a JDK method whose return type the compiler enhances as nullable, annotated not nullable, which wins
abstract class InheritedNotNullWeakReference : com.xemantic.kotlin.introspection.test.other.JavaNotNullWeakReference("")

// A JDK member inherited through a Java class, returning a platform type there, merged with a nullable member of a Kotlin interface,
// more specific, whatever the order of the supertypes
interface NullableGetter {
    fun get(): String?
}

abstract class InheritedJavaSupplierNullableGetter :
    com.xemantic.kotlin.introspection.test.other.JavaInheritingSupplier<String>(), NullableGetter

abstract class InheritedNullableGetterJavaSupplier :
    NullableGetter, com.xemantic.kotlin.introspection.test.other.JavaInheritingSupplier<String>()

interface NullableComputeIfAbsent {
    fun computeIfAbsent(key: String, mappingFunction: java.util.function.Function<in String, out String>): String?
}

abstract class InheritedJavaMapNullableComputeIfAbsent :
    com.xemantic.kotlin.introspection.test.other.JavaInheritingMap<String, String>(), NullableComputeIfAbsent

abstract class JavaCharSequenceSubclass : java.lang.CharSequence

// The generic methods of a Java class reached through a raw Java supertype, which the compiler sees erased
abstract class InheritedJavaRawGeneric : com.xemantic.kotlin.introspection.test.other.JavaRawGenericMid()

// The size() of java.util.LinkedHashSet declared abstract again by a Java subclass, whose members kotlin-reflect cannot describe
abstract class InheritedReabstractedSizeSet : com.xemantic.kotlin.introspection.test.other.JavaReabstractedSizeSet()

// A type variable of a Java class annotated not nullable, given a nullable type argument
abstract class InheritedJavaNotNullTypeVariable : com.xemantic.kotlin.introspection.test.other.JavaNotNullTypeVariableBase<String?>()

// The overrides of a Java class not annotated, inheriting the nullability annotations of the methods they override
abstract class InheritedJavaAnnotationInheriting : com.xemantic.kotlin.introspection.test.other.JavaAnnotationInheriting()

// The type arguments, and the array elements, of a Java class annotated by type annotations
abstract class InheritedJavaTypeUseNullability : com.xemantic.kotlin.introspection.test.other.JavaTypeUseNullability()

// The members of Java classes marked by @NullMarked of JSpecify, by their class, by their outer class, or by their package
abstract class InheritedJavaNullMarked : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedBase<String, String?>()

abstract class InheritedJavaNullUnmarked : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedBase.Unmarked()

abstract class InheritedJavaNullMarkedNested : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedBase.Nested()

abstract class InheritedJavaNullMarkedPackage : com.xemantic.kotlin.introspection.test.marked.JavaNullMarkedPackageBase()

// The invoke operator of a function reference type, and of a suspend one, named as a supertype
abstract class InheritedFunctionReferenceType : kotlin.reflect.KFunction1<Int, String>

abstract class InheritedSuspendFunctionReferenceType : kotlin.reflect.KSuspendFunction1<Int, String>

// A Java class marked by @NullMarked overriding an annotated method of a Java class not marked, not annotated itself
abstract class InheritedJavaNullMarkedOverriding : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedOverriding()

// The members of a generic Java subclass of java.util.HashMap reached through its raw subclass
abstract class InheritedJavaRawSourceMap : com.xemantic.kotlin.introspection.test.other.JavaRawSourceMapMid()

// Java classes marked by @NullUnmarked, by their class, by their outer class, or by their package, overriding annotated methods
abstract class InheritedJavaNullUnmarkedOverriding : com.xemantic.kotlin.introspection.test.other.JavaNullUnmarkedOverriding()

abstract class InheritedJavaNullUnmarkedOuter : com.xemantic.kotlin.introspection.test.other.JavaNullUnmarkedOuter.Inner()

abstract class InheritedJavaNullUnmarkedPackage : com.xemantic.kotlin.introspection.test.unmarked.JavaNullUnmarkedPackageOverriding()

// The member of the nearest class wins over the ones of the interfaces, also in a hierarchy which is all part of the API,
// whatever the order of the supertypes: open of the abstract member a superclass implements, next to an unrelated interface,
// so that a subclass of NearestClassImplementingSub need not override f(),
// open, abstract, or final of the member a superclass overrides, merged with a redeclaration of the root interface,
// so that a subclass of NearestClassReabstractingRedeclaringSub has to override f(),
// and a subclass of NearestClassFinalRedeclaringSub cannot, unchecked by the build
interface NearestClassFace {
    fun f(): Int
}

abstract class NearestClassAbstract {
    abstract fun f(): Int
}

abstract class NearestClassImplementing : NearestClassAbstract() {
    override fun f(): Int = 1
}

abstract class NearestClassImplementingSub : NearestClassFace, NearestClassImplementing()

class NearestClassImplementingConcrete : NearestClassImplementingSub()

interface NearestClassRoot {
    fun f(): Int
}

interface NearestClassRedeclaring : NearestClassRoot {
    override fun f(): Int
}

abstract class NearestClassImplemented : NearestClassRoot {
    override fun f(): Int = 1
}

abstract class NearestClassReabstracting : NearestClassImplemented() {
    abstract override fun f(): Int
}

abstract class NearestClassFinal : NearestClassImplemented() {
    final override fun f(): Int = 2
}

abstract class NearestClassImplementedRedeclaringSub : NearestClassRedeclaring, NearestClassImplemented()

class NearestClassImplementedRedeclaringConcrete : NearestClassImplementedRedeclaringSub()

abstract class NearestClassReabstractingRedeclaringSub : NearestClassRedeclaring, NearestClassReabstracting()

abstract class NearestClassFinalRedeclaringSub : NearestClassRedeclaring, NearestClassFinal()

// and the method of a Java class implementing the abstract member of an internal class, next to an unrelated interface,
// so that a subclass of JavaImplementingInternalSub need not override f()
abstract class JavaImplementingInternalSub : com.xemantic.kotlin.introspection.test.other.JavaImplementingInternal(), NearestClassFace

class JavaImplementingInternalConcrete : JavaImplementingInternalSub()

abstract class JavaImplementingInternalFaceFirstSub : NearestClassFace, com.xemantic.kotlin.introspection.test.other.JavaImplementingInternal()

// and the method of a Java class implementing the member of an internal interface, alone, or next to an unrelated interface,
// so that a subclass of JavaImplementingInternalInterfaceSub, or of JavaImplementingInternalInterfaceFaceSub, need not override f()
internal interface NearestClassInternalFace {
    fun f(): Int
}

abstract class JavaImplementingInternalInterfaceSub : com.xemantic.kotlin.introspection.test.other.JavaImplementingInternalInterface()

class JavaImplementingInternalInterfaceConcrete : JavaImplementingInternalInterfaceSub()

abstract class JavaImplementingInternalInterfaceFaceSub :
    NearestClassFace, com.xemantic.kotlin.introspection.test.other.JavaImplementingInternalInterface()

class JavaImplementingInternalInterfaceFaceConcrete : JavaImplementingInternalInterfaceFaceSub()

// and an abstract member of an internal class, or interface, which a Java class leaves unimplemented, inherited through it,
// so that a concrete subclass has to override it, checked by the build, alone, or next to an unrelated interface declaring it too
abstract class JavaNotImplementingInternalSub : com.xemantic.kotlin.introspection.test.other.JavaNotImplementingInternal()

class JavaNotImplementingInternalConcrete : JavaNotImplementingInternalSub() {
    override fun f(): Int = 1
}

abstract class JavaNotImplementingInternalFaceSub : com.xemantic.kotlin.introspection.test.other.JavaNotImplementingInternal(), NearestClassFace

abstract class JavaNotImplementingInternalInterfaceSub : com.xemantic.kotlin.introspection.test.other.JavaNotImplementingInternalInterface()

class JavaNotImplementingInternalInterfaceConcrete : JavaNotImplementingInternalInterfaceSub() {
    override fun f(): Int = 1
}

abstract class JavaNotImplementingInternalPropertySub : com.xemantic.kotlin.introspection.test.other.JavaNotImplementingInternalProperty()

class JavaNotImplementingInternalPropertyConcrete : JavaNotImplementingInternalPropertySub() {
    override val x: Int = 1
}

// unless a Java class below implements it, or a Kotlin class overrides it
abstract class JavaImplementingBelowNotImplementingInternalSub : com.xemantic.kotlin.introspection.test.other.JavaImplementingBelowNotImplementingInternal()

class JavaImplementingBelowNotImplementingInternalConcrete : JavaImplementingBelowNotImplementingInternalSub()

abstract class JavaNotImplementingInternalOverride : com.xemantic.kotlin.introspection.test.other.JavaNotImplementingInternal() {
    override fun f(): Int = 1
}

abstract class JavaNotImplementingInternalOverrideSub : JavaNotImplementingInternalOverride()

// also next to the method of the Java class overloading it, of another JVM type, primitive or boxed, a JVM method of its own
internal abstract class InternalBoxedPut {
    abstract fun put(k: Int?): Int
}

abstract class JavaPrimitivePutBelowInternalBoxedSub : com.xemantic.kotlin.introspection.test.other.JavaPrimitivePutBelowInternalBoxed()

class JavaPrimitivePutBelowInternalBoxedConcrete : JavaPrimitivePutBelowInternalBoxedSub() {
    override fun put(k: Int?): Int = k ?: 0
}

internal abstract class InternalPrimitivePut {
    abstract fun put(k: Int): Int
}

abstract class JavaBoxedPutBelowInternalPrimitiveSub : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowInternalPrimitive()

class JavaBoxedPutBelowInternalPrimitiveConcrete : JavaBoxedPutBelowInternalPrimitiveSub() {
    override fun put(k: Int): Int = k
}

// taking the type argument the Java class gives as a platform type, so that put(null) compiles
internal abstract class InternalGenericPut<T> {
    abstract fun put(t: T): Int
}

abstract class JavaInternalIntegerPutWithDefaultBoxedImpl : com.xemantic.kotlin.introspection.test.other.JavaInternalIntegerPutWithDefaultBoxed()

abstract class JavaInternalStringPutWithAbstractImpl : com.xemantic.kotlin.introspection.test.other.JavaInternalStringPutWithAbstract()

abstract class PrimitiveJavaInternalIntegerPutImpl : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveInternalIntegerPut()

abstract class JavaNotImplementingInternalGenericPutSub : com.xemantic.kotlin.introspection.test.other.JavaNotImplementingInternalGenericPut()

fun JavaNotImplementingInternalGenericPutSub.putNull(): Int = put(null)

// or its member of a body, implementing the abstract method of a Java interface merged with it, taking a boxed type,
// so that a concrete subclass compiles, checked by the build, like put(null), and the argument named by the Kotlin member
internal abstract class InternalOpenPut<T> {
    open fun put(t: T): String = ""
}

abstract class JavaInternalOpenIntegerPutWithAbstractBoxedImpl : com.xemantic.kotlin.introspection.test.other.JavaInternalOpenIntegerPutWithAbstractBoxed()

class JavaInternalOpenIntegerPutWithAbstractBoxedConcrete : JavaInternalOpenIntegerPutWithAbstractBoxedImpl()

fun JavaInternalOpenIntegerPutWithAbstractBoxedImpl.putNull(): String = put(null)

fun JavaInternalOpenIntegerPutWithAbstractBoxedImpl.putNamed(): String = put(t = 1)

// and a type argument the Java class gives annotated nullable is taken as given, so that put(null) compiles,
// by the method of the Java class overriding the member, and next to another path giving a platform type, declared after it
abstract class BoxedJavaPutOverInternalNullableIntegerImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverInternalNullableInteger()

fun BoxedJavaPutOverInternalNullableIntegerImpl.putNull(): String = put(null)

// the @NotNull of put(Integer) and the @Nullable Integer given for the T of put(t: T) disagree, a platform type then
abstract class NotNullBoxedJavaPutOverInternalNullableIntegerImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutOverInternalNullableInteger()

fun NotNullBoxedJavaPutOverInternalNullableIntegerImpl.putNull(): String = put(t = null)

// the @Nullable String given for the T of the internal put(t: T) and the String of StringPut disagree, a platform type then,
// while put(String) overrides both, taking their parameter name
abstract class JavaStringPutOverInternalNullableStringPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaStringPutOverInternalNullableStringPut()

class JavaStringPutOverInternalNullableStringPutConcrete : JavaStringPutOverInternalNullableStringPutImpl()

fun JavaStringPutOverInternalNullableStringPutImpl.putNull(): String = put(t = null)

abstract class JavaNullableIntegerPutBaseBeforeIntegerPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableIntegerPutBase(), com.xemantic.kotlin.introspection.test.other.JavaIntegerPutInterface

fun JavaNullableIntegerPutBaseBeforeIntegerPutJoin.putNull(): String = put(null)

// the member of the internal class, declared first, wins also over the one of a Kotlin interface merged with it,
// given a type argument annotated not null: one member taking the platform type, so that put(null) compiles
internal abstract class InternalAbstractPut<T> {
    abstract fun put(t: T): String
}

abstract class JavaInternalIntegerPutWithNotNullGenericPutImpl : com.xemantic.kotlin.introspection.test.other.JavaInternalIntegerPutWithNotNullGenericPut()

fun JavaInternalIntegerPutWithNotNullGenericPutImpl.putNull(): String = put(t = null)

abstract class JavaInternalOpenStringPutWithNotNullGenericPutImpl : com.xemantic.kotlin.introspection.test.other.JavaInternalOpenStringPutWithNotNullGenericPut()

class JavaInternalOpenStringPutWithNotNullGenericPutConcrete : JavaInternalOpenStringPutWithNotNullGenericPutImpl()

fun JavaInternalOpenStringPutWithNotNullGenericPutImpl.putNull(): String = put(t = null)

abstract class JavaInternalIntegerPutBaseNotNullIntegerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaInternalIntegerPutBase(), com.xemantic.kotlin.introspection.test.other.JavaNotNullIntegerPutInterface

fun JavaInternalIntegerPutBaseNotNullIntegerJoin.putNull(): String = put(t = null)

// the put(Integer) of a Java class overriding the member of the internal class, declared first, takes Int!,
// also joined with the member given @NotNull Integer, which names the argument
abstract class BoxedJavaPutOverInternalIntegerNotNullIntegerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverInternalInteger(), com.xemantic.kotlin.introspection.test.other.JavaNotNullIntegerPutInterface

class BoxedJavaPutOverInternalIntegerNotNullIntegerJoinConcrete : BoxedJavaPutOverInternalIntegerNotNullIntegerJoin()

fun BoxedJavaPutOverInternalIntegerNotNullIntegerJoin.putNull(): String = put(t = null)

// and so next to members given @Nullable Integer, and Integer, by the Java class inheriting the method: one member, named by Kotlin
abstract class BoxedJavaPutOverInternalIntegerNullableAndDefaultPutImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverInternalIntegerNullableAndDefaultPut()

class BoxedJavaPutOverInternalIntegerNullableAndDefaultPutConcrete : BoxedJavaPutOverInternalIntegerNullableAndDefaultPutImpl()

fun BoxedJavaPutOverInternalIntegerNullableAndDefaultPutImpl.putNull(): String = put(t = null)

// the method of a Java class merged with the one of a Java interface, and the member of a Kotlin interface given String by Java:
// one member, named by Kotlin
abstract class JavaStringAcceptorInterfaceGenericAcceptorJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringAcceptor(),
    com.xemantic.kotlin.introspection.test.other.JavaStringAcceptorInterface,
    com.xemantic.kotlin.introspection.test.other.JavaStringGenericAcceptorInterface

fun JavaStringAcceptorInterfaceGenericAcceptorJoin.acceptNull() = accept(t = null)

// the put(Integer) of a Java class below a Kotlin class joining a Java-given path, the Int it gives itself, and a put(int),
// implements the member of the path declared first, taking Int!, and named by it, so that put(t = null) compiles
abstract class IntegerPutBaseIntPutPrimitiveJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerPutBase(), GenericPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaPrimitivePutInterface

abstract class BoxedJavaPutBelowIntegerPutBaseIntPutPrimitiveJoinImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowIntegerPutBaseIntPutPrimitiveJoin()

fun BoxedJavaPutBelowIntegerPutBaseIntPutPrimitiveJoinImpl.putNull(): String = put(t = null)

// a put(@NotNull Integer) does not implement the member given Int?, nor the one returning CharSequence, given Integer by Java,
// which a concrete subclass has to implement
interface GenericCharSequencePut<T> {
    fun put(t: T): CharSequence
}

abstract class NotNullBoxedJavaPutNullableIntPutCharSequencePutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPut(), GenericPut<Int?>, com.xemantic.kotlin.introspection.test.other.JavaIntegerCharSequencePutInterface

// the put(int) of a Java class below a Kotlin class joining the abstract member of an internal class, returning CharSequence,
// with a member given Int, implements both, so that an empty concrete subclass compiles
internal abstract class InternalAbstractCharSequencePut<T> {
    abstract fun put(t: T): CharSequence
}

abstract class InternalCharSequencePutIntDefaultPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaInternalIntegerCharSequencePutBase(), GenericDefaultPut<Int>

abstract class PrimitiveJavaPutBelowInternalCharSequencePutIntDefaultPutJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaPrimitivePutBelowInternalCharSequencePutIntDefaultPutJoin()

class PrimitiveJavaPutBelowInternalCharSequencePutIntDefaultPutJoinConcrete : PrimitiveJavaPutBelowInternalCharSequencePutIntDefaultPutJoinImpl()

// the method of a Java interface listed in place of the member of an internal class of a less specific return type
// takes the names of its parameters
abstract class JavaInternalIntegerCharSequencePutWithAbstractBoxedImpl :
    com.xemantic.kotlin.introspection.test.other.JavaInternalIntegerCharSequencePutWithAbstractBoxed()

fun JavaInternalIntegerCharSequencePutWithAbstractBoxedImpl.putNamed(): String = put(t = 1)

// a Kotlin class joining a member given Int by Kotlin with the one given @NotNull Integer by Java has one member taking Int,
// which the put(Integer) of a Java subclass does not override, a member of its own, so that put(null) compiles
interface GenericDefaultPut<T> {
    fun put(t: T): String = ""
}

abstract class IntDefaultPutNotNullIntegerJoin : GenericDefaultPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaNotNullIntegerPutInterface

abstract class BoxedJavaPutBelowIntDefaultPutNotNullIntegerJoinImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowIntDefaultPutNotNullIntegerJoin()

class BoxedJavaPutBelowIntDefaultPutNotNullIntegerJoinConcrete : BoxedJavaPutBelowIntDefaultPutNotNullIntegerJoinImpl()

fun BoxedJavaPutBelowIntDefaultPutNotNullIntegerJoinImpl.putNull(): String = put(null)

// the put(Integer) of a Java class does not implement the member given Int by the Kotlin class itself,
// though a Java interface declared before gives Integer
abstract class BoxedJavaPutIntegerPutInterfaceIntPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPut(), com.xemantic.kotlin.introspection.test.other.JavaIntegerPutInterface, GenericPut<Int>

class BoxedJavaPutIntegerPutInterfaceIntPutJoinConcrete : BoxedJavaPutIntegerPutInterfaceIntPutJoin() {
    override fun put(t: Int): String = ""
}

// a member given a type argument annotated nullable is one with the member of a class taking the platform type
abstract class OpenGenericPut<T> {
    open fun put(t: T): String = ""
}

abstract class JavaOpenIntegerPutWithNullableGenericPutAndDefaultImpl : com.xemantic.kotlin.introspection.test.other.JavaOpenIntegerPutWithNullableGenericPutAndDefault()

class JavaOpenIntegerPutWithNullableGenericPutAndDefaultConcrete : JavaOpenIntegerPutWithNullableGenericPutAndDefaultImpl()

// type arguments annotated not null and nullable disagree, a platform type then
abstract class BoxedJavaPutOfNotNullAndNullableIntegerPutImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOfNotNullAndNullableIntegerPut()

fun BoxedJavaPutOfNotNullAndNullableIntegerPutImpl.putNull(): String = put(t = null)

// the same, the @Nullable Integer given through the generic JavaGenericMidPut<T>
abstract class BoxedJavaPutOfNotNullAndNullableMidIntegerPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOfNotNullAndNullableMidIntegerPut()

fun BoxedJavaPutOfNotNullAndNullableMidIntegerPutImpl.putNull(): String = put(t = null)

// the same, through JavaNullMarkedGenericMidPut<T>, marked by @NullMarked, which passes its T on as given
abstract class BoxedJavaPutOfNotNullAndNullableNullMarkedMidIntegerPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOfNotNullAndNullableNullMarkedMidIntegerPut()

fun BoxedJavaPutOfNotNullAndNullableNullMarkedMidIntegerPutImpl.putNull(): String = put(t = null)

abstract class StringJavaPutOfStringPutAndNullableStringImpl :
    com.xemantic.kotlin.introspection.test.other.JavaStringPutOfStringPutAndNullableString()

fun StringJavaPutOfStringPutAndNullableStringImpl.putNull(): String = put(t = null)

interface GenericGet<T> {
    fun get(t: T): T
}

// the get(String) of the Java class is an operator for the compiler, though the get(t: T) of GenericGet is not
abstract class StringJavaGetImpl : com.xemantic.kotlin.introspection.test.other.JavaStringGet()

fun StringJavaGetImpl.getIndexed(): String = this[""]

interface GenericTypedReturnPut<T, R> {
    fun put(t: T): R
}

// the put(t: T): R of GenericTypedReturnPut<Int, String>, declared first, returning String, like the put(t: T) of GenericPut<Integer>,
// is the one the Kotlin class joins them into, taking Int, which the put(Integer) of a Java subclass does not override
abstract class TypedReturnPutOpenGenericPutJoin :
    GenericTypedReturnPut<Int, String>, com.xemantic.kotlin.introspection.test.other.JavaIntegerPutInterface

abstract class BoxedJavaPutBelowTypedReturnPutOpenGenericPutJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowTypedReturnPutOpenGenericPutJoin()

interface IntReturnPut {
    fun put(t: Int): Int
}

// the put(t: T): R of GenericTypedReturnPut<Integer, Integer>, returning Int!, given by a Java class, declared first,
// is less specific than the put(t: Int): Int of IntReturnPut, the one the Kotlin class joins them into
abstract class TypedReturnIntReturnPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerIntegerTypedReturnPut(), IntReturnPut

abstract class BoxedJavaPutBelowTypedReturnIntReturnPutJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowTypedReturnIntReturnPutJoin()

interface NullableTypeParameterPut<T> {
    fun put(t: T?): String
}

// one member of the put(t: T?) of NullableTypeParameterPut<Integer> and the put(t: T) of GenericPut<@NotNull Integer>,
// which put(Integer) implements, taking Int!
abstract class BoxedJavaPutOfNullableTypeParameterPutAndNotNullIntegerImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOfNullableTypeParameterPutAndNotNullInteger()

fun BoxedJavaPutOfNullableTypeParameterPutAndNotNullIntegerImpl.putNull(): String = put(null)

// the put(t: T): R a Java interface gives Integer and String, returning String!, is less specific than the put(t: T) of GenericPut<Int>,
// returning String, the one the Kotlin class joins them into, taking Int, also declared after it
abstract class JavaTypedReturnPutIntPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerStringTypedReturnPutInterface, GenericPut<Int>

abstract class BoxedJavaPutBelowJavaTypedReturnPutIntPutJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowJavaTypedReturnPutIntPutJoin()

// K2 groups the members around the put(t: T) of GenericPut<@Nullable Integer>, declared first, taking Int?,
// which the one of OpenGenericPut<Integer>, taking Int!, joins, unlike the put(t: T): R of GenericTypedReturnPut<Int, String>,
// taking Int, a member apart, which the put(Integer) of a Java subclass does not override
abstract class NullableOpenTypedReturnPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableIntegerPutInterface,
    com.xemantic.kotlin.introspection.test.other.JavaIntegerOpenGenericPut(),
    GenericTypedReturnPut<Int, String>

abstract class BoxedJavaPutBelowNullableOpenTypedReturnPutJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowNullableOpenTypedReturnPutJoin()

// the put(t: T) of GenericCharSequencePut reached along two paths, given Integer by Java first, and Int by Kotlin,
// next to the put(t: T) of GenericPut<@NotNull Integer>
abstract class CharSequencePutTwiceNotNullIntegerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerCharSequencePut(), GenericCharSequencePut<Int>,
    com.xemantic.kotlin.introspection.test.other.JavaNotNullIntegerPutInterface

abstract class NotNullBoxedJavaPutBelowCharSequencePutTwiceJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutBelowCharSequencePutTwiceJoin()

class NotNullBoxedJavaPutBelowCharSequencePutTwiceJoinConcrete : NotNullBoxedJavaPutBelowCharSequencePutTwiceJoinImpl()

// a Kotlin interface giving Int, not nullable, to the generic JavaGenericMidPut<T>
interface IntGenericMidPut : com.xemantic.kotlin.introspection.test.other.JavaGenericMidPut<Int>

// a generic Kotlin interface passing its type parameter on to JavaGenericMidPut<T> as nullable
interface NullableTypeParameterMidPut<T> : com.xemantic.kotlin.introspection.test.other.JavaGenericMidPut<T?>

interface IntNullableTypeParameterMidPut : NullableTypeParameterMidPut<Int>

abstract class BoxedJavaPutOfIntMidAndNotNullIntegerPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOfIntMidAndNotNullIntegerPut()

abstract class NotNullBoxedJavaPutOfNullableTypeParameterMidAndNotNullIntegerPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutOfNullableTypeParameterMidAndNotNullIntegerPut()

fun NotNullBoxedJavaPutOfNullableTypeParameterMidAndNotNullIntegerPutImpl.putNull(): String = put(t = null)

abstract class BoxedJavaPutOfNullableIntegerNotNullMidPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOfNullableIntegerNotNullMidPut()

// the same through the superclass
abstract class BoxedJavaPutOfNullableIntegerNotNullMidBaseImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOfNullableIntegerNotNullMidBase()

// one member of the put(Integer) of JavaBoxedPutOverOpenGenericPut, taking Int!, and of the put(t: T) of GenericPut<@NotNull Integer>,
// typed like the former, declared first
abstract class BoxedJavaPutOverOpenGenericPutNotNullIntegerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverOpenGenericPut(),
    com.xemantic.kotlin.introspection.test.other.JavaNotNullIntegerPutInterface

abstract class BoxedJavaPutBelowOpenGenericPutNotNullIntegerJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowOpenGenericPutNotNullIntegerJoin()

class BoxedJavaPutBelowOpenGenericPutNotNullIntegerJoinConcrete : BoxedJavaPutBelowOpenGenericPutNotNullIntegerJoinImpl()

fun BoxedJavaPutBelowOpenGenericPutNotNullIntegerJoinImpl.putNull(): String = put(null)

// the put(t: T) of OpenGenericPut<Integer>, given by a Java class, taking Int!, joined with the put(t: T) of GenericPut<Int>,
// given the primitive type by the Kotlin class itself, one member typed like the former, declared first
abstract class BoxedJavaPutOverOpenGenericPutIntPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerOpenGenericPut(), GenericPut<Int>

abstract class BoxedJavaPutBelowOpenGenericPutIntPutJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowOpenGenericPutIntPutJoin()

class BoxedJavaPutBelowOpenGenericPutIntPutJoinConcrete : BoxedJavaPutBelowOpenGenericPutIntPutJoinImpl()

fun BoxedJavaPutBelowOpenGenericPutIntPutJoinImpl.putNull(): String = put(t = null)

interface GenericRenamedPut<T> {
    fun put(q: T): String
}

// while the abstract method of a Java interface taking the primitive type is a member of its own, left to a concrete subclass
abstract class JavaInternalOpenIntegerPutWithAbstractPrimitiveImpl : com.xemantic.kotlin.introspection.test.other.JavaInternalOpenIntegerPutWithAbstractPrimitive()

class JavaInternalOpenIntegerPutWithAbstractPrimitiveConcrete : JavaInternalOpenIntegerPutWithAbstractPrimitiveImpl() {
    override fun put(key: Int): String = ""
}

// and so the abstract member of the internal class merged with the method of a Java interface, also a default one,
// which does not implement it, the argument named by the Kotlin member
fun JavaInternalStringPutWithAbstractImpl.putNamed(): Int = put(t = "")

fun JavaInternalIntegerPutWithDefaultBoxedImpl.putNamed(): Int = put(t = 1)

class JavaInternalIntegerPutWithDefaultBoxedConcrete : JavaInternalIntegerPutWithDefaultBoxedImpl() {
    override fun put(t: Int?): Int = 0
}

abstract class JavaInternalStringPutWithDefaultImpl : com.xemantic.kotlin.introspection.test.other.JavaInternalStringPutWithDefault()

class JavaInternalStringPutWithDefaultConcrete : JavaInternalStringPutWithDefaultImpl() {
    override fun put(t: String?): Int = 0
}

// next to a default method taking the primitive type, a member of its own
abstract class JavaInternalIntegerPutWithDefaultPrimitiveImpl : com.xemantic.kotlin.introspection.test.other.JavaInternalIntegerPutWithDefaultPrimitive()

class JavaInternalIntegerPutWithDefaultPrimitiveConcrete : JavaInternalIntegerPutWithDefaultPrimitiveImpl() {
    override fun put(t: Int?): Int = 0
}

// and the member of an internal interface, which the default method of a Java interface implements, or the other way round,
// so that a concrete subclass compiles, checked by the build
internal interface InternalGenericPutFace<T> {
    fun put(t: T): Int
}

abstract class JavaInternalIntegerPutFaceWithDefaultBoxed :
    com.xemantic.kotlin.introspection.test.other.JavaInternalIntegerPutFace(), com.xemantic.kotlin.introspection.test.other.JavaDefaultBoxedPut

class JavaInternalIntegerPutFaceWithDefaultBoxedConcrete : JavaInternalIntegerPutFaceWithDefaultBoxed()

fun JavaInternalIntegerPutFaceWithDefaultBoxed.putNamed(): Int = put(t = null)

internal interface InternalOpenPutFace<T> {
    fun put(t: T): String = ""
}

abstract class JavaInternalOpenIntegerPutFaceWithAbstractBoxed :
    com.xemantic.kotlin.introspection.test.other.JavaInternalOpenIntegerPutFace(), com.xemantic.kotlin.introspection.test.other.JavaBoxedPutInterface

class JavaInternalOpenIntegerPutFaceWithAbstractBoxedConcrete : JavaInternalOpenIntegerPutFaceWithAbstractBoxed()

fun JavaInternalOpenIntegerPutFaceWithAbstractBoxed.putNamed(): String = put(t = null)

// and so through a Kotlin class exposing an internal supertype, though only with an error suppressed
@Suppress("EXPOSED_SUPER_CLASS")
abstract class KotlinNotImplementingInternal : HiddenMergedInternalAbstract()

abstract class KotlinNotImplementingInternalSub : KotlinNotImplementingInternal()

class KotlinNotImplementingInternalConcrete : KotlinNotImplementingInternalSub() {
    override fun f(): Int = 1
}

// inherited from the nearest public Java class, which the user code can name, below a package-private one
abstract class JavaBelowPackagePrivateNotImplementingInternalSub :
    com.xemantic.kotlin.introspection.test.other.JavaPublicBelowPackagePrivateNotImplementingInternal()

// next to a member of an interface deprecated as hidden, merged with it, inherited when the Java class is declared first,
// while the compiler picks the hidden one when the interface is declared first, though a concrete subclass has to implement it
interface HiddenFaceOverInternal {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun f(): Int
}

abstract class JavaNotImplementingInternalHiddenFaceSub :
    com.xemantic.kotlin.introspection.test.other.JavaNotImplementingInternal(), HiddenFaceOverInternal

fun JavaNotImplementingInternalHiddenFaceSub.callF(): Int = f()

abstract class HiddenFaceJavaNotImplementingInternalSub :
    HiddenFaceOverInternal, com.xemantic.kotlin.introspection.test.other.JavaNotImplementingInternal()

// the members of an internal class, or interface, which are not abstract, inherited through a Java class alike,
// open, or final, so that a concrete subclass need not override them
internal abstract class InternalOpenMembers {
    open fun g(): Int = 1
    fun h(): Int = 2
    val pv: Int = 1
}

abstract class JavaExtendingInternalOpenSub : com.xemantic.kotlin.introspection.test.other.JavaExtendingInternalOpen()

class JavaExtendingInternalOpenConcrete : JavaExtendingInternalOpenSub() {
    override fun g(): Int = 3
}

internal interface InternalDefaultFace {
    fun d(): Int = 1
}

abstract class JavaImplementingInternalDefaultSub : com.xemantic.kotlin.introspection.test.other.JavaImplementingInternalDefault()

class JavaImplementingInternalDefaultConcrete : JavaImplementingInternalDefaultSub()

// the method of a Java class implements the member of an internal interface a Java subclass implements, unrelated to it,
// so that a subclass of JavaPlainFImplementingInternalFaceSub need not override f()
abstract class JavaPlainFImplementingInternalFaceSub : com.xemantic.kotlin.introspection.test.other.JavaPlainFImplementingInternalFace()

class JavaPlainFImplementingInternalFaceConcrete : JavaPlainFImplementingInternalFaceSub()

// while the methods of a Java superclass win over the members of a body of an internal interface the Java class implements,
// so that a subclass of JavaFinalFAbstractGImplementingInternalDefaultsSub cannot override f(), and has to implement g()
internal interface InternalDefaultFG {
    fun f(): Int = 2
    fun g(): Int = 2
}

abstract class JavaFinalFAbstractGImplementingInternalDefaultsSub :
    com.xemantic.kotlin.introspection.test.other.JavaFinalFAbstractGImplementingInternalDefaults()

// and so when the internal interface overrides the members of a public one, which is listed in its place
interface PublicFG {
    fun f(): Int
    fun g(): Int
}

internal interface InternalOverridingDefaultFG : PublicFG {
    override fun f(): Int = 2
    override fun g(): Int = 2
}

abstract class JavaFinalFAbstractGImplementingInternalOverridingDefaultsSub :
    com.xemantic.kotlin.introspection.test.other.JavaFinalFAbstractGImplementingInternalOverridingDefaults()

// the members of an internal interface reached through a package-private Java interface, inherited from the public one
// extending it, which the user code can name, like the members reached through a package-private Java class
internal interface InternalFaceBelowPackagePrivateJava {
    fun a3(): Int
    fun d3(): Int = 1
}

abstract class JavaPublicFaceBelowPackagePrivateSub : com.xemantic.kotlin.introspection.test.other.JavaPublicFaceBelowPackagePrivate

// A Kotlin class extending java.util.AbstractList and implementing MutableList, whose members K2 merges,
// picking the Java method of AbstractList, first, when not returning a platform type
abstract class InheritedJavaListDiamond : java.util.AbstractList<String>(), MutableList<String>

// The same diamond of MutableList declared first, whose members K2 picks then
abstract class InheritedKotlinFirstListDiamond : MutableList<String>, java.util.AbstractList<String>()

// The members of java.util.Hashtable, which is no pure implementation of MutableMap, taking platform types
abstract class InheritedStringHashtable : java.util.Hashtable<String, String>()

// java.util.Hashtable merged with MutableMap, whose computeIfAbsent K2 picks, as the one of Hashtable returns V!
abstract class InheritedStringHashtableMapDiamond : java.util.Hashtable<String, String>(), MutableMap<String, String>

// The methods of java.util.ArrayList reached through a Java subclass passing its type variable, taking platform types
abstract class InheritedJavaComparableArrayList : com.xemantic.kotlin.introspection.test.other.JavaComparableArrayList<String>()

// A Java subclass of java.util.LinkedHashSet, whose own add kotlin-reflect cannot describe
abstract class InheritedJavaLinkedHashSetSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaLinkedHashSetSubclass<String>()

// A Java subclass of java.util.LinkedHashSet overriding toArray, which kotlin-reflect cannot describe either
abstract class InheritedJavaToArrayLinkedHashSetSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaToArrayLinkedHashSetSubclass<String>()

// overriding the generic toArray(T[]) by its erasure, which the toArray the compiler generates in this class does not override
abstract class InheritedJavaRawToArrayLinkedHashSetSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaRawToArrayLinkedHashSetSubclass<String>()

abstract class InheritedJavaRawToArrayArrayListSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaRawToArrayArrayListSubclass<String>()

// declaring toArray() itself, next to the toArray(T[]) the compiler generates, which is no member either
abstract class JavaRawToArrayArrayListSubclassOverridingToArray :
    com.xemantic.kotlin.introspection.test.other.JavaRawToArrayArrayListSubclass<String>() {
    override fun toArray(): Array<Any?> = super.toArray()
}

// overriding the toArray(IntFunction) of java.util.Collection, which Kotlin hides of it
abstract class InheritedJavaGeneratedToArrayLinkedHashSetSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaGeneratedToArrayLinkedHashSetSubclass<String>()

// java.util.function.Function reached first through a Java interface giving it platform type arguments, and then directly,
// whose apply K2 takes of the second one, not returning a platform type
abstract class InheritedJavaFunctionDiamond :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunction<String>, java.util.function.Function<String, String>

abstract class InheritedJavaBiFunctionDiamond :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeBiFunction<String>, java.util.function.BiFunction<String, String, String>

// java.util.function.Consumer reached alike, whose accept returns no platform type, so that K2 takes the first one
abstract class InheritedJavaConsumerDiamond :
    com.xemantic.kotlin.introspection.test.other.JavaTypeConsumer<String>, java.util.function.Consumer<String>

// java.util.function.Function implemented by a Java class, whose apply returns String!, and declared again,
// whose apply K2 takes of the second one, not returning a platform type
abstract class InheritedJavaFunctionImplementationDiamond :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(),
    java.util.function.Function<String, String>

// and through a Java subclass of it, which joins nothing itself, the same apply
abstract class InheritedJavaFunctionImplementationDiamondSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaFunctionImplementationDiamondSubclass()

// and through a Java subclass of it implementing NullableStringApplier, which merges the one member of the join with its apply,
// whatever its nullability, into one member of the types of the join (#452)
abstract class InheritedJavaFunctionImplementationDiamondNullableStringApplierJavaJoin :
    com.xemantic.kotlin.introspection.test.other.JavaFunctionImplementationDiamondNullableStringApplierJoin()

// the same one member merged with the apply(x: String) of StringApplier named next to it (#452)
abstract class InheritedJavaFunctionImplementationDiamondNullableStringApplierJavaJoinStringApplier :
    com.xemantic.kotlin.introspection.test.other.JavaFunctionImplementationDiamondNullableStringApplierJoin(), StringApplier

interface NullableToStringApplier {
    fun apply(x: String?): String
}

// a Java class implementing Function<String, String> by an apply(String), joined with Function<String?, String?>,
// whose Java subclass implements NullableToStringApplier, below a Kotlin class naming NullableStringApplier first (#452)
abstract class JavaStringFunctionImplementationNullableJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringFunctionImplementation(), java.util.function.Function<String?, String?>

abstract class NullableStringApplierJavaStringFunctionNullableJoinNullableToStringApplier :
    NullableStringApplier, com.xemantic.kotlin.introspection.test.other.JavaStringFunctionNullableJoinNullableToStringApplier()

// a Java subclass of a join given nullable type arguments implementing StringApplier, of a more specific return type (#452)
abstract class InheritedJavaNullableFunctionImplementationDiamondStringApplierJavaJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableFunctionImplementationDiamondStringApplier()

interface IntApplier {
    fun apply(x: Int): Int
}

// and next to an unrelated overload of a Kotlin interface, the same apply
abstract class InheritedJavaFunctionImplementationDiamondWithOverload :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(),
    java.util.function.Function<String, String>, IntApplier

// given nullable type arguments when declared again, which the apply K2 takes is of
abstract class InheritedJavaNullableFunctionImplementationDiamond :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(),
    java.util.function.Function<String?, String?>

// java.util.function.Consumer implemented alike, whose accept returns no platform type, so that K2 takes the first one
abstract class InheritedJavaConsumerImplementationDiamond :
    com.xemantic.kotlin.introspection.test.other.JavaTypeConsumerImplementation<String>(), java.util.function.Consumer<String>

// declared again by a Kotlin interface giving nullable type arguments, which the apply K2 takes is of,
// not of the ones given through the Java class
interface NullableStringFunction : java.util.function.Function<String?, String?>

abstract class InheritedJavaFunctionImplementationNullableInterfaceJoin :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(), NullableStringFunction

interface TypeFunction<T> : java.util.function.Function<T, T>

abstract class InheritedJavaFunctionImplementationGenericInterfaceJoin :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(), TypeFunction<String?>

// declared again by a Java interface given a nullable type argument, which the apply K2 takes is of,
// though reached through a Java class giving platform type arguments, like the first path
abstract class InheritedJavaFunctionImplementationNullableJavaInterfaceJoin :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(),
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunction<String?>

// which gives the String of its parameter itself, a platform type, and the nullable return type
abstract class InheritedJavaFunctionImplementationHalfNullableJavaInterfaceJoin :
    com.xemantic.kotlin.introspection.test.other.JavaFunctionImplementation2<String, Int>(),
    com.xemantic.kotlin.introspection.test.other.JavaStringFunction<Int?>

interface NullableStringApplier {
    fun apply(x: String?): String?
}

// next to a Kotlin overload the apply of the Java class implements, of a less specific return type,
// K2 still takes the apply of Function<String, String>, naming its parameter after the Kotlin member
abstract class InheritedJavaFunctionImplementationDiamondWithNullableMember :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(),
    java.util.function.Function<String, String>, NullableStringApplier

// unlike the member of the Kotlin interface named again below the join of the Java class with the Function alone,
// which kotlinc keeps apart, abstract, taking null (#397)
abstract class InheritedJavaFunctionImplementationDiamondNullableStringApplier :
    InheritedJavaFunctionImplementationDiamond(), NullableStringApplier

// which a subclass inherits as it is, the single member of its single supertype (#397)
abstract class InheritedJavaFunctionImplementationDiamondWithNullableMemberSubclass :
    InheritedJavaFunctionImplementationDiamondWithNullableMember()

// and so does a subclass of it, both members (#429)
abstract class InheritedJavaFunctionImplementationDiamondNullableStringApplierSubclass :
    InheritedJavaFunctionImplementationDiamondNullableStringApplier()

// the join of the Function named first has the same one member, taking no null (#429)
abstract class InheritedFunctionJavaImplementationDiamond :
    java.util.function.Function<String, String>,
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>()

// which a class below merges with a Kotlin member taking no null either (#429)
abstract class InheritedFunctionJavaImplementationDiamondCharSequenceApplier :
    InheritedFunctionJavaImplementationDiamond(), CharSequenceApplier

// while the one member of the join of the Function given nullable type arguments takes null,
// kept apart from the Kotlin member taking no null (#429)
abstract class InheritedJavaNullableFunctionImplementationDiamondCharSequenceApplier :
    InheritedJavaNullableFunctionImplementationDiamond(), CharSequenceApplier

// and through a Java subclass of it, joining nothing itself, which does not merge them again (#452)
abstract class InheritedJavaNullableFunctionImplementationDiamondCharSequenceApplierJavaSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaNullableFunctionImplementationDiamondCharSequenceApplierSubclass()

interface TypeApplier<T> {
    fun apply(x: T): T
}

abstract class InheritedJavaFunctionImplementationDiamondWithNullableGenericMember :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(),
    java.util.function.Function<String, String>, TypeApplier<String?>

// the same join of a type parameter, given by a subclass (#397)
abstract class GenericJavaFunctionImplementationDiamondWithNullableGenericMember<T> :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<T>(),
    java.util.function.Function<T, T>, TypeApplier<T?>

abstract class InheritedGenericJavaFunctionImplementationDiamondWithNullableGenericMember :
    GenericJavaFunctionImplementationDiamondWithNullableGenericMember<String>()

// the apply of the Java class returns the flexible (Mutable)List<String!>!, as specific as the MutableList<String>
// of the Function declared again, which K2 takes
abstract class InheritedJavaListFunctionImplementationMutableDiamond :
    com.xemantic.kotlin.introspection.test.other.JavaListFunctionImplementation<String>(),
    java.util.function.Function<MutableList<String>, MutableList<String>>

// the most specific apply of the ones returning no platform type: of Function<String, String>, declared after a Java interface given String?
abstract class InheritedJavaFunctionImplementationNullableJavaInterfaceDiamond :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(),
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunction<String?>,
    java.util.function.Function<String, String>

// reached first through a Java interface giving platform type arguments, its apply is merged with both
abstract class InheritedJavaFunctionDiamondWithNullableMember :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunction<String>,
    java.util.function.Function<String, String>, NullableStringApplier

// the apply of the Java class, declared first, taking String!, is merged with both the Kotlin members
abstract class InheritedJavaFunctionImplementationApplierNullableMemberJoin :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(), TypeApplier<String>,
    NullableStringApplier

interface StringFunction : java.util.function.Function<String, String>

// the join of the Function reached through a Kotlin interface named first, of the same one member (#429)
abstract class StringFunctionJavaImplementationJoin :
    StringFunction, com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>()

// which a class below keeps apart from the apply(x: String?), abstract (#429)
abstract class StringFunctionJavaImplementationJoinNullableStringApplier :
    StringFunctionJavaImplementationJoin(), NullableStringApplier

// the same join of the Function reached through a Kotlin interface passing it on (#397)
abstract class InheritedJavaFunctionImplementationStringFunctionWithNullableMember :
    com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(), StringFunction, NullableStringApplier

// A Kotlin interface of two members, the apply of Function<String, String>, and the apply(x: String?)
interface NullableStringApplierFunctionJoin : NullableStringApplier, StringFunction

// which a Java interface extending it, and StringFunction again, merges into one
abstract class InheritedJavaNullableStringApplierFunctionJoinAgain :
    com.xemantic.kotlin.introspection.test.other.JavaNullableStringApplierFunctionJoinAgain

// A Kotlin class below a join inherits the members it keeps apart, each of them
abstract class GenericBoxedJavaPrimitiveGenericPutJoinSubclass : GenericBoxedJavaPrimitiveGenericPutJoin()

interface CharSequenceApplier {
    fun apply(x: String): CharSequence
}

// the apply of the Java class, returning String!, is merged with the apply(x: String) declared first, the apply(x: String?) stays apart
abstract class CharSequenceApplierJavaFunctionImplementationNullableMemberJoin :
    CharSequenceApplier, com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(), NullableStringApplier

abstract class CharSequenceApplierJavaFunctionImplementationNullableMemberJoinSubclass :
    CharSequenceApplierJavaFunctionImplementationNullableMemberJoin()

interface RenamedCharSequenceApplier {
    fun apply(c: String): CharSequence
}

// the same, the apply of the Java class taking the name of the apply(c: String) it is merged with, so that apply(c = null) compiles,
// and apply(x = null) calls the apply(x: String?) apart from it (#425)
abstract class RenamedCharSequenceApplierJavaFunctionImplementationNullableMemberJoin :
    RenamedCharSequenceApplier, com.xemantic.kotlin.introspection.test.other.JavaSameTypeFunctionImplementation<String>(), NullableStringApplier

// A Kotlin interface of two members, the apply of Function<String?, String?>, and the apply(x: String): CharSequence
interface NullableFunctionCharSequenceApplierJoin : java.util.function.Function<String?, String?>, CharSequenceApplier

// the apply(x: String?) declared before it is merged with the former only
abstract class InheritedNullableStringApplierNullableFunctionCharSequenceApplierJoin :
    NullableStringApplier, NullableFunctionCharSequenceApplierJoin

// the Java interface joining the apply(x: String?) with the apply of Function<String, String> contributes one member,
// merged with the apply of Function<String, String> declared before it
abstract class InheritedStringFunctionJavaNullableStringApplierFunctionJoinAgain :
    StringFunction, com.xemantic.kotlin.introspection.test.other.JavaNullableStringApplierFunctionJoinAgain

interface NullableStringAcceptor {
    fun accept(s: String?)
}

interface DefaultStringAcceptor {
    fun accept(s: String) {}
}

// the accept(s: String) of a body is listed next to the accept(s: String?), which stays abstract
abstract class InheritedNullableStringAcceptorConsumerDefaultStringAcceptorJoin :
    NullableStringAcceptor, java.util.function.Consumer<String>, DefaultStringAcceptor

// the apply(String) of the Java class, declared first, is merged with both, of which K2 picks the one of Function<String, String>,
// named by the Kotlin member
abstract class InheritedJavaStringApplierFunctionNullableMemberJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringApplier(), java.util.function.Function<String, String>, NullableStringApplier

abstract class InheritedJavaConsumerFirstImplementationDiamond :
    java.util.function.Consumer<String>, com.xemantic.kotlin.introspection.test.other.JavaTypeConsumerImplementation<String>()

// the get() of the Java class returns String!, more specific than the CharSequence of the Supplier declared again, so that K2 takes it
abstract class InheritedJavaCovariantSupplierImplementationDiamond :
    com.xemantic.kotlin.introspection.test.other.JavaStringReturningSupplier(), java.util.function.Supplier<CharSequence>

// java.util.TreeMap inherits the default remove(Object, Object) of java.util.Map, taking platform types
abstract class InheritedStringTreeMap : java.util.TreeMap<String, String>()

// The bounds of the type parameters of the methods of Java classes, marked by @NullMarked, or annotated not nullable
abstract class InheritedJavaNullMarkedBounds : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedBounds()

abstract class InheritedJavaNotNullBounds : com.xemantic.kotlin.introspection.test.other.JavaNotNullBounds()

// The overrides of a Java class not marked, inheriting the types of a Java class marked by @NullMarked, also through another one
abstract class InheritedJavaNullMarkedBaseOverriding : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedBaseOverriding()

abstract class InheritedJavaNullMarkedBaseOverridingDown :
    com.xemantic.kotlin.introspection.test.other.JavaNullMarkedBaseOverridingDown()

// The overrides of a Java class marked by @NullMarked, inheriting the type variable annotated not nullable, given a nullable type argument
abstract class InheritedJavaNullMarkedTypeVariableOverriding :
    com.xemantic.kotlin.introspection.test.other.JavaNullMarkedTypeVariableOverriding<String?>()

// The overrides of Java classes annotated otherwise than the methods they override, of platform types then
abstract class InheritedJavaConflictingOverriding : com.xemantic.kotlin.introspection.test.other.JavaConflictingOverriding()

abstract class InheritedJavaNullMarkedConflictingOverriding :
    com.xemantic.kotlin.introspection.test.other.JavaNullMarkedConflictingOverriding()

// The override of a Java class not annotated, of the methods of its supertypes annotated otherwise
abstract class InheritedJavaDisagreeingOverriding : com.xemantic.kotlin.introspection.test.other.JavaDisagreeingOverriding()

// The get() of a Java superclass, merged with the one of a Java interface annotated nullable through the bridge of a Java class
abstract class InheritedJavaBridgedGet : com.xemantic.kotlin.introspection.test.other.JavaBridgedGet()

// A Kotlin class extending a generic Java class, reached raw through a Java subclass, see JavaRawThroughKotlinMid
abstract class KotlinRawThroughBase<T> : com.xemantic.kotlin.introspection.test.other.JavaRawThroughKotlinBase<T>() {
    fun <U> pick(value: T, other: U): U = other
}

abstract class InheritedJavaRawThroughKotlin : com.xemantic.kotlin.introspection.test.other.JavaRawThroughKotlinMid()

// The size() of a Java interface, which the size of Set, implemented by java.util.HashSet, does not implement
abstract class InheritedJavaSizeFaceSet : java.util.HashSet<String>(), com.xemantic.kotlin.introspection.test.other.JavaSizeFace

// The vararg contains, and compareTo, of a Java subclass of java.util.LinkedHashSet, whose members kotlin-reflect cannot describe
abstract class InheritedJavaVarargContainsSet : com.xemantic.kotlin.introspection.test.other.JavaVarargContainsSet()

// The overrides of type variables given by Java classes not marked, of a type variable of a Java class marked by @NullMarked,
// passed through by a generic subclass, or given a type argument annotated nullable,
// and of a Java class marked by @NullUnmarked in between, which inherit no mark
abstract class InheritedJavaGenericPassing : com.xemantic.kotlin.introspection.test.other.JavaGenericPassing<String?>()

abstract class InheritedJavaGenericPassingBottom : com.xemantic.kotlin.introspection.test.other.JavaGenericPassingBottom()

abstract class InheritedJavaNullableArgumentPassing : com.xemantic.kotlin.introspection.test.other.JavaNullableArgumentPassing()

abstract class InheritedJavaNullUnmarkedMidBottom : com.xemantic.kotlin.introspection.test.other.JavaNullUnmarkedMidBottom()

// The methods marked by @NullMarked of a Java class not marked, and their override
abstract class InheritedJavaMethodNullMarked : com.xemantic.kotlin.introspection.test.other.JavaMethodNullMarked<String>()

// The methods marked by @NullMarked of a Java class not marked, inherited through a Java subclass marked by it
abstract class InheritedJavaMethodNullMarkedSub : com.xemantic.kotlin.introspection.test.other.JavaMethodNullMarkedSub()

abstract class InheritedJavaMethodNullMarkedOverriding : com.xemantic.kotlin.introspection.test.other.JavaMethodNullMarkedOverriding()

// A Java subclass of java.util.HashSet implementing JavaSizeFace, whose size() implements the one of the interface
abstract class InheritedJavaSizeFaceHashSet : com.xemantic.kotlin.introspection.test.other.JavaSizeFaceHashSet()

// The overrides of the type variable of a Java class marked by @NullMarked, given through the type variables
// of Java classes not marked, which inherit platform types, and given directly, which inherits the mark
abstract class InheritedJavaPassingMidOverriding : com.xemantic.kotlin.introspection.test.other.JavaPassingMidOverriding()

abstract class InheritedJavaPassingMid2Overriding : com.xemantic.kotlin.introspection.test.other.JavaPassingMid2Overriding()

abstract class InheritedJavaPassingDirect : com.xemantic.kotlin.introspection.test.other.JavaPassingDirect()

// The getters of a Java superclass, which kotlinc also offers as synthetic properties, like `name` of getName(),
// but not the one of a Java field of the same name, like `code`,
// while a Kotlin override of a Java getter, like getLabel(), is offered as one too, unlike another Kotlin function, like getOwn()
open class SyntheticPropertyHolder : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyBase() {
    override fun getLabel(): String = ""
    fun getOwn(): String = ""
}

// The getters of java.lang.Thread, like getName(), offered as the var name, with setName(String)
class SyntheticPropertyThread : Thread()

// The getters of a Java superclass, like getName(), next to an extension property of the name of its synthetic property,
// which kotlinc does not read instead, see SyntheticPropertyExtended.name
class SyntheticPropertyExtended : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyBase()

val SyntheticPropertyExtended.name: Int get() = 0

// A getter of a generic Java class overridden by a generic Kotlin subclass, offered as the var value with the inherited setValue(T)
open class SyntheticPropertyGenericHolder<T> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyBox<T>() {
    override fun getValue(): T = throw UnsupportedOperationException()
}

// Kotlin functions named like getters, overridden, or implemented, by Java methods, which kotlinc offers no synthetic properties of,
// as the topmost declarations are Kotlin ones, also through a Kotlin override of the Java method
abstract class KotlinGetterBase {
    abstract fun getCs(): CharSequence
    open fun getKb(): String = ""
}

interface KotlinGetterFace {
    fun getK(): String
}

class KotlinGetterJavaOverrideSub : com.xemantic.kotlin.introspection.test.other.JavaKotlinGetterOverride() {
    override fun getKb(): String = ""
}

class KotlinGetterJavaImplementationSub : com.xemantic.kotlin.introspection.test.other.JavaKotlinGetterImplementation() {
    override fun getK(): String = ""
}

// A getter declared by both a Java interface and a Kotlin one, which kotlinc offers as the var w,
// as one of its topmost declarations is a Java one, inherited, overridden, or implemented by a Java class
interface KotlinGetterW {
    fun getW(): String
}

abstract class SyntheticPropertyDiamond : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyFace, KotlinGetterW

class SyntheticPropertyDiamondOverride : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyFace, KotlinGetterW {
    override fun getW(): String = ""
    override fun setW(w: String) {}
}

class SyntheticPropertyJavaDiamondSub : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyDiamond()

// The getters of a Java superclass next to setters which kotlinc takes, or does not take, for the setter of the synthetic property
open class SyntheticPropertySetters : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertySetters()

// A getter overridden by a Java superclass returning a subtype, which the setter of the getter overridden still sets
open class SyntheticPropertyCovariant : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyCovariant()

// Kotlin overrides of the getters, and the setters, of a Java superclass, of their own nullability:
// getNick() returns the String which setNick(String) takes, getName() a String? which setName(String) does not take,
// while setBar(String?) still sets the String of getBar(), as it overrides the setter of the getter overridden
open class SyntheticPropertyKotlinSetters : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertySetters() {
    override fun getNick(): String = ""
    override fun getName(): String? = null
    override fun setName(name: String) {}
    override fun getBar(): String = ""
    override fun setBar(bar: String?): com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertySetters = this
}

// The accessors of the type variable of a Java class marked by @NullMarked, given by a Java class not marked,
// and its accessors of a star projection, and of Object
abstract class SyntheticPropertyMarkedBoxOfString :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyMarkedBoxOfString()

// A Kotlin class passing its type parameter to the type variable of a Java class marked by @NullMarked,
// given a platform type by a Java class not marked in turn
abstract class KotlinSyntheticPropertyMarkedBox<U> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyMarkedBox<U>()

abstract class SyntheticPropertyKotlinBoxOfString :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyKotlinBoxOfString()

// The public setter of an interface, taken before the protected one of the superclass
abstract class SyntheticPropertyFaceFirst : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyFaceFirst()

// The public setter of a farther interface, taken before the protected one of the nearer superclass
abstract class SyntheticPropertyFarFaceFirst : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyFarFaceFirst()

// The private setter of the Java class declaring the getter, taken before the public one of its superclass
class SyntheticPropertyHiddenSetterMid : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyHiddenSetterMid()

// The private setter of the Java class declaring the getter, taken before the public one of its Kotlin superclass
open class KotlinSyntheticPropertyPrimitiveSetter {
    open fun setHidden(hidden: Int) {}
}

class SyntheticPropertyHiddenOverKotlinSetter : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyHiddenOverKotlinSetter()

// The private setters of a generic Java superclass, kept unsubstituted: setValue(T) passed over for the public setValue(String)
// of its superclass, unlike setCount(Integer), taken before the public setCount(int)
abstract class SyntheticPropertyGenericPrivateSetter :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericPrivateSetter<String>()

// The protected and package-private setters of a generic Java superclass, substituted, taken before the public ones above (#372)
class SyntheticPropertyGenericHiddenSetter :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericHiddenSetterMid<Int>()

class SyntheticPropertyGenericHiddenSetterBelowJava : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericHiddenSetterLow()

// The private setter of a Java class below the one declaring the getter, taken before the public one of the class above
class SyntheticPropertyHiddenSetterBelow : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyHiddenSetterBelow()

// The package-private setter of a Java class above the one declaring the getter, taken before the public one of its superclass
class SyntheticPropertyPackageSetterAbove : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyPackageSetterGetter()

// The setW(@NonNull Integer) of a Java class, taken for the synthetic property, next to its JVM twin, a Kotlin setW(w: Int)
interface KotlinSyntheticPropertyPrimitiveSetterW {
    fun setW(w: Int)
}

abstract class SyntheticPropertyBoxedSetterTwin : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyBoxedSetterTwin()

// The internal setP(p: T) of a generic Kotlin class, taken by kotlinc for the class given its type argument,
// which it cannot call then, but calls anyway from another module through a generic subclass, Kotlin or Java (#372, #405)
open class KotlinSyntheticPropertyInternalSetter<T> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalSetterGetter<T>() {
    internal fun setP(p: T) {}
}

class SyntheticPropertyInternalSetterDirect : KotlinSyntheticPropertyInternalSetter<Int>()

open class KotlinSyntheticPropertyInternalSetterMid<W> : KotlinSyntheticPropertyInternalSetter<W>()

class SyntheticPropertyInternalSetterThroughKotlin : KotlinSyntheticPropertyInternalSetterMid<Int>()

class SyntheticPropertyInternalSetterThroughJava : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalSetterMid<Int>()

// The internal setP(p: Int?) of a Kotlin class which is not generic, which kotlinc takes, and cannot call,
// also through a generic subclass, Kotlin or Java, so that the public setP(int) of its Java superclass is not taken (#405)
open class KotlinSyntheticPropertyNonGenericInternalSetter :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalSetterIntegerGetter() {
    internal fun setP(p: Int?) {}
}

open class KotlinSyntheticPropertyNonGenericInternalSetterMid<W> : KotlinSyntheticPropertyNonGenericInternalSetter()

class SyntheticPropertyNonGenericInternalSetterThroughKotlin : KotlinSyntheticPropertyNonGenericInternalSetterMid<Int>()

class SyntheticPropertyNonGenericInternalSetterThroughJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNonGenericInternalSetterMid<Int>()

// The internal setP(p: Int?) of a generic Kotlin class, taking no type of its type parameter, which kotlinc calls from another module (#405)
open class KotlinSyntheticPropertyGenericInternalIntSetter<T> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyIntegerGetter() {
    internal fun setP(p: Int?) {}
}

class SyntheticPropertyGenericInternalIntSetter : KotlinSyntheticPropertyGenericInternalIntSetter<String>()

// The internal setP(p: Int?) of a generic Kotlin class passing its type parameter to the generic Java class of the getter,
// which kotlinc takes, and cannot call, from another module, unless through a generic subclass (#405)
open class KotlinSyntheticPropertyGenericGetterInternalIntSetter<T> :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericGetter<T>() {
    internal fun setP(p: Int?) {}
}

class SyntheticPropertyGenericGetterInternalIntSetterDirect : KotlinSyntheticPropertyGenericGetterInternalIntSetter<Int>()

open class KotlinSyntheticPropertyGenericGetterInternalIntSetterMid : KotlinSyntheticPropertyGenericGetterInternalIntSetter<Int>()

class SyntheticPropertyGenericGetterInternalIntSetterThroughMid : KotlinSyntheticPropertyGenericGetterInternalIntSetterMid()

open class KotlinSyntheticPropertyGenericGetterInternalIntSetterGenericMid<W> : KotlinSyntheticPropertyGenericGetterInternalIntSetter<Int>()

class SyntheticPropertyGenericGetterInternalIntSetterThroughGenericMid : KotlinSyntheticPropertyGenericGetterInternalIntSetterGenericMid<Int>()

// The internal setP(p: Int?) of a generic Kotlin class below the generic Java class of the getter, given Int by a class between,
// which kotlinc takes, and cannot call, from another module, unless through a generic subclass, like when given the type parameter (#405)
open class KotlinSyntheticPropertyGenericGetterConstantMid<X> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericGetter<Int>()

open class KotlinSyntheticPropertyConstantGetterInternalSetter<T> : KotlinSyntheticPropertyGenericGetterConstantMid<T>() {
    internal fun setP(p: Int?) {}
}

class SyntheticPropertyConstantGetterInternalSetterDirect : KotlinSyntheticPropertyConstantGetterInternalSetter<String>()

open class KotlinSyntheticPropertyConstantGetterInternalSetterGenericMid<W> : KotlinSyntheticPropertyConstantGetterInternalSetter<W>()

class SyntheticPropertyConstantGetterInternalSetterThroughGenericMid : KotlinSyntheticPropertyConstantGetterInternalSetterGenericMid<String>()

// The internal setP(p: T) of a generic Kotlin class passing T? to the generic Java class of the getter,
// which sets no property of the nullable type, also through a generic subclass, as kotlinc reports 'val' cannot be reassigned (#405)
open class KotlinSyntheticPropertyNullableGetterInternalSetter<T> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericGetter<T?>() {
    internal fun setP(p: T) {}
}

open class KotlinSyntheticPropertyNullableGetterInternalSetterMid<W> : KotlinSyntheticPropertyNullableGetterInternalSetter<W>()

class SyntheticPropertyNullableGetterInternalSetterThroughMid : KotlinSyntheticPropertyNullableGetterInternalSetterMid<Int>()

// through a generic Java subclass, which kotlinc reads the getter of as a platform type, set by the setP(p: T)
class SyntheticPropertyNullableGetterInternalSetterThroughJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNullableGetterInternalSetterMid<Int>()

// through a Java class below a generic class giving Int, which passes on no type variable, so that the getter stays nullable
open class KotlinSyntheticPropertyNullableGetterInternalSetterFixedMid<W> : KotlinSyntheticPropertyNullableGetterInternalSetter<Int>()

class SyntheticPropertyNullableGetterInternalSetterThroughFixedJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNullableGetterInternalSetterFixedLow()

// through a generic Java class passing its type variable annotated not null, or marked by @NullMarked, which gives no platform type,
// so that the getter stays nullable, as kotlinc reports 'val' cannot be reassigned (#450)
class SyntheticPropertyNullableGetterInternalSetterThroughNotNullPassingJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNullableGetterInternalSetterNotNullPassing<Int>()

class SyntheticPropertyNullableGetterInternalSetterThroughMarkedPassingJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNullableGetterInternalSetterMarkedPassing<Int>()

// but through a generic Java class passing its type variable, as written, to the marked one, which kotlinc reads as a platform type
class SyntheticPropertyNullableGetterInternalSetterBelowMarkedPassingJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNullableGetterInternalSetterBelowMarkedPassing<Int>()

// or through a Java class giving it a type not annotated at the top, a platform type too
class SyntheticPropertyNullableGetterInternalSetterListBelowMarkedPassingJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNullableGetterInternalSetterListBelowMarkedPassing()

// through a generic Java subclass giving Integer, which kotlinc reads as a platform type too, set by the setP(p: T) (#433)
class SyntheticPropertyNullableGetterInternalSetterThroughGivingJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNullableGetterInternalSetterGiving<String>()

// through a Java class giving Integer to the generic Kotlin subclass passing its type parameter on (#433)
class SyntheticPropertyNullableGetterInternalSetterThroughGivingJavaLow :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNullableGetterInternalSetterGivingLow()

// The internal setP(p: T & Any) of a generic Kotlin class, which sets no property of T?, also through a generic subclass,
// nor one of the unbounded type parameter of a generic subclass, but one of Int, as kotlinc reports 'val' cannot be reassigned (#405)
open class KotlinSyntheticPropertyNullableGetterNotNullSetter<T> :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericGetter<T?>() {
    internal fun setP(p: T & Any) {}
}

open class KotlinSyntheticPropertyNullableGetterNotNullSetterMid<W> : KotlinSyntheticPropertyNullableGetterNotNullSetter<W>()

class SyntheticPropertyNullableGetterNotNullSetterThroughMid : KotlinSyntheticPropertyNullableGetterNotNullSetterMid<Int>()

open class KotlinSyntheticPropertyNotNullSetter<T> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericGetter<T>() {
    internal fun setP(p: T & Any) {}
}

open class KotlinSyntheticPropertyNotNullSetterMid<W> : KotlinSyntheticPropertyNotNullSetter<W>()

class SyntheticPropertyNotNullSetterThroughMid : KotlinSyntheticPropertyNotNullSetterMid<Int>()

// The internal setP(p: T) of a generic Kotlin class below a getter of T annotated not null, which sets no property
// of the unbounded type parameter of a generic subclass, read as W & Any, but one of Int (#405)
open class KotlinSyntheticPropertyNotNullGetterInternalSetter<T> :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNotNullGenericGetter<T>() {
    internal fun setP(p: T) {}
}

open class KotlinSyntheticPropertyNotNullGetterInternalSetterMid<W> : KotlinSyntheticPropertyNotNullGetterInternalSetter<W>()

class SyntheticPropertyNotNullGetterInternalSetterThroughMid : KotlinSyntheticPropertyNotNullGetterInternalSetterMid<Int>()

// through a generic Java subclass passing its type variable on, which kotlinc reads as a platform type,
// set by the setP(p: T) on a generic Kotlin subclass of it, also for its unbounded type parameter (#433)
open class KotlinSyntheticPropertyNotNullGetterInternalSetterBelowJava<W> :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNotNullGetterInternalSetterMid<W>()

// nor through a Java class giving Integer below a Kotlin class giving W?, the setP(p: T) taking Int?,
// as kotlinc reports 'val' cannot be reassigned (#433)
open class KotlinSyntheticPropertyNotNullGetterInternalSetterNullableMid<W> : KotlinSyntheticPropertyNotNullGetterInternalSetter<W?>()

class SyntheticPropertyNotNullGetterInternalSetterThroughJavaBelowNullable :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNotNullGetterInternalSetterBelowNullable()

// but not through one marked by @NullMarked, which gives no platform type, as kotlinc reports 'val' cannot be reassigned (#433)
open class KotlinSyntheticPropertyNotNullGetterInternalSetterBelowMarkedJava<W> :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyNotNullGetterInternalSetterMarkedMid<W>()

// The internal setP(p: T) of an abstract generic Kotlin class implementing the getter of a generic Java interface,
// overridden to return Int? below a generic Java subclass, which kotlinc calls from another module, the type read as a platform type (#433)
abstract class KotlinSyntheticPropertyInterfaceGetterInternalSetter<T> :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericInterfaceGetter<T> {
    internal fun setP(p: T) {}
}

class SyntheticPropertyInterfaceGetterInternalSetterThroughJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInterfaceGetterInternalSetterMid<Int>() {
    override fun getP(): Int? = null
}

// The internal setP(p: T) of a generic Kotlin class, below a Kotlin class overriding the getter of the generic Java class
// to return W?, reached through a generic Java subclass, which kotlinc calls from another module (#433)
open class KotlinSyntheticPropertyOverriddenGetterInternalSetter<T> :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericGetter<T>() {
    internal fun setP(p: T) {}
}

open class KotlinSyntheticPropertyOverriddenGetterInternalSetterMid<W> : KotlinSyntheticPropertyOverriddenGetterInternalSetter<W>() {
    override fun getP(): W? = null
}

class SyntheticPropertyOverriddenGetterInternalSetterThroughJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyOverriddenGetterInternalSetterMid<Int>()

// The internal setP(p: T) of a generic Kotlin class below the Java class of a getter of Integer, which is not generic,
// which kotlinc calls from another module, also given its type argument directly (#405)
open class KotlinSyntheticPropertyIntegerGetterInternalSetter<T> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyIntegerGetter() {
    internal fun setP(p: T) {}
}

class SyntheticPropertyIntegerGetterInternalSetterDirect : KotlinSyntheticPropertyIntegerGetterInternalSetter<Int>()

// The internal setP(p: T) of a generic Kotlin class, the only setter, which kotlinc calls from another module
// through a generic subclass, also on the subclass itself (#405)
open class KotlinSyntheticPropertyInternalOnlySetter<T> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGenericGetter<T>() {
    internal fun setP(p: T) {}
}

open class KotlinSyntheticPropertyInternalOnlySetterMid<W> : KotlinSyntheticPropertyInternalOnlySetter<W>()

class SyntheticPropertyInternalOnlySetterThroughKotlin : KotlinSyntheticPropertyInternalOnlySetterMid<Int>()

// through a generic Java subclass giving Integer annotated not null, read as Int, no platform type,
// so that the setP(p: T) sets no getter overridden to return Int?, as kotlinc reports 'val' cannot be reassigned (#433)
class SyntheticPropertyInternalOnlySetterNotNullGivingOverride :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterNotNullGiving<Int>() {
    override fun getP(): Int? = null
}

// through a generic Java subclass giving Integer to a Kotlin class giving List<W>, which kotlinc takes as declared,
// so that the setP(p: T) sets no getter overridden to return List<Int>?, as kotlinc reports 'val' cannot be reassigned (#433)
open class KotlinSyntheticPropertyInternalOnlySetterListMid<W> : KotlinSyntheticPropertyInternalOnlySetter<List<W>>()

// through a generic Java subclass passing its type variable annotated nullable, which kotlinc sets by the setP(p: T) (#433)
class SyntheticPropertyInternalOnlySetterThroughNullablePassingJava :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterNullablePassing<Int>()

// through a Java class marked by @NullMarked below a Kotlin class giving W?, which kotlinc sets by the setP(p: T) (#433)
open class KotlinSyntheticPropertyInternalOnlySetterNullableMid<W> : KotlinSyntheticPropertyInternalOnlySetter<W?>()

class SyntheticPropertyInternalOnlySetterThroughMarkedJavaBelowNullable :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterMarkedBelowNullable<Int>()

// through a Java class giving Integer to one passing its type variable annotated not null, read as Int, no platform type,
// so that the setP(p: T) sets no getter overridden to return Int?, as kotlinc reports 'val' cannot be reassigned (#433)
class SyntheticPropertyInternalOnlySetterNotNullPassingOverride :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterNotNullPassingLow() {
    override fun getP(): Int? = null
}

class SyntheticPropertyInternalOnlySetterListGivingOverride :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterListGiving<Int>() {
    override fun getP(): List<Int>? = null
}

// through a generic Kotlin subclass giving Int?, so that the setP(p: T) takes the Int? the getter returns,
// which kotlinc calls from another module (#450)
open class KotlinSyntheticPropertyInternalOnlySetterNullableGiving<W> : KotlinSyntheticPropertyInternalOnlySetter<Int?>()

class SyntheticPropertyInternalOnlySetterThroughNullableGiving : KotlinSyntheticPropertyInternalOnlySetterNullableGiving<Int>()

// overriding the getter to return Int, as kotlinc takes the setP(p: T) for the Int? of the getter it overrides (#450)
class SyntheticPropertyInternalOnlySetterThroughNullableGivingOverride : KotlinSyntheticPropertyInternalOnlySetterNullableGiving<Int>() {
    override fun getP(): Int = 1
}

// through a Java class giving Integer annotated not null below a generic Java class passing its type variable, as written,
// which keeps the platform type Int! the setP(p: T) takes, set also for a getter overridden to return Int? (#450)
class SyntheticPropertyInternalOnlySetterNotNullBelowPassingOverride :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterNotNullBelowPassing() {
    override fun getP(): Int? = null
}

// through a Java class giving a List of Integer, the (Mutable)List<Int!>! the setP(p: T) takes,
// set also for a getter overridden to return MutableList<Int?>? (#450)
class SyntheticPropertyInternalOnlySetterJavaListOverride :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterJavaListGiving() {
    override fun getP(): MutableList<Int?>? = null
}

// given List<Int> through a generic Java class passing its type variable, as written, the (List<Int>)! the setP(p: T) takes,
// set also for a getter overridden to return List<Int>? (#450)
class SyntheticPropertyInternalOnlySetterKotlinListBelowPassingOverride :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterPassing<List<Int>>() {
    override fun getP(): List<Int>? = null
}

// through a generic Java class passing its type variable, as written, to a marked one of a nullable bound,
// which keeps the platform type Int! the setP(p: T) takes, set also for a getter overridden to return Int? (#450)
class SyntheticPropertyInternalOnlySetterBelowMarkedPassingOverride :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterBelowMarkedPassing<Int>() {
    override fun getP(): Int? = null
}

// through a Java class extending it raw, and a generic Kotlin class overriding the getter to return Any?,
// whose internal setP(p: T) taking the erasure kotlinc cannot call from another module (cannot access) (#450)
open class KotlinSyntheticPropertyInternalOnlySetterBelowRaw<W> :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterRaw() {
    override fun getP(): Any? = null
}

class SyntheticPropertyInternalOnlySetterBelowRawLeaf : KotlinSyntheticPropertyInternalOnlySetterBelowRaw<Int>()

// through a Java class extending raw a generic Java class passing its type variable annotated nullable,
// overriding the getter to return Any?, which the setP(p: T) taking the erasure sets, as kotlinc calls it from another module (#450)
class SyntheticPropertyInternalOnlySetterRawBelowNullablePassingOverride :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyInternalOnlySetterRawBelowNullablePassing<Int>() {
    override fun getP(): Any? = null
}

// The internal setP(p: T) of a generic Kotlin class below the getter of a generic Java class marked by @NullMarked,
// set through a Java class passing its type variable annotated not null, and a Java class below it overriding the getter,
// given Int?, as kotlinc calls it from another module (#450)
open class KotlinSyntheticPropertyMarkedGetterInternalSetter<T> : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyMarkedGenericGetter<T>() {
    internal fun setP(p: T) {}
}

class SyntheticPropertyMarkedGetterInternalSetterThroughGetterOverride :
    com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyMarkedGetterInternalSetterGetterOverride<Int?>()

// a generic Kotlin subclass giving W & Any, so that the setP(p: T) takes the W & Any the getter returns,
// which kotlinc calls from another module (#450)
open class KotlinSyntheticPropertyInternalOnlySetterNotNullMid<W> : KotlinSyntheticPropertyInternalOnlySetter<W & Any>()

// The internal setP(p: T) of a generic Kotlin class above the Java class of the getter, which gives it Integer,
// called by kotlinc from another module, though the subclass is not generic (#405)
open class KotlinSyntheticPropertyInternalSetterAbove<T> {
    internal fun setP(p: T) {}
}

class SyntheticPropertyInternalSetterAboveGetter : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyGetterBelowInternalSetter()

// The private and internal setters of a Kotlin class, taken before the public ones of its Java superclass
open class SyntheticPropertyKotlinPrivateSetters : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyPrimitiveSetters() {
    private fun setK(k: Int?) {}
    internal fun setI(i: Int?) {}
}

// The protected setter declared first, taken before the public one, which a final class cannot call, unlike an open one
class SyntheticPropertyFinalProtectedSetterFirst : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyProtectedSetterFirst()

open class SyntheticPropertyOpenProtectedSetterFirst : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyProtectedSetterFirst()

abstract class NullMarkedObjectWildcards : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedObjectWildcards()

// A final class, which cannot call the protected setPr(String) of its Java superclass
class SyntheticPropertyFinal : com.xemantic.kotlin.introspection.test.other.JavaSyntheticPropertyBase()

// The members of a Java class marked by @NullMarked, inherited through Java classes not overriding them,
// giving its type variables type arguments, their own type variables, or none
abstract class InheritedJavaNullMarkedArguments : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedArguments()

abstract class InheritedJavaNullMarkedArgumentsGeneric :
    com.xemantic.kotlin.introspection.test.other.JavaNullMarkedArgumentsGeneric<String>()

abstract class InheritedJavaNullMarkedArgumentsMid : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedArgumentsMid<String>()

abstract class InheritedJavaNullMarkedArgumentsBottom : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedArgumentsBottom()

// The type variable of a Java class not marked, kept as given, see InheritedJavaGenericPassing, given String
abstract class InheritedJavaGenericPassingNotNull : com.xemantic.kotlin.introspection.test.other.JavaGenericPassing<String>()

// The members of a generic Java class, inherited through Java classes giving its type variable a type argument annotated nullable
abstract class InheritedJavaNullableArguments : com.xemantic.kotlin.introspection.test.other.JavaNullableArguments()

abstract class InheritedJavaNullableArgumentsOverriding : com.xemantic.kotlin.introspection.test.other.JavaNullableArgumentsOverriding()

abstract class InheritedJavaNestedNullableArguments : com.xemantic.kotlin.introspection.test.other.JavaNestedNullableArguments()

// The bar(String) of a Java superclass, which Java classes join with the one of interfaces annotating its parameter,
// unlike a Kotlin class joining them itself
abstract class InheritedJavaBarImpl : com.xemantic.kotlin.introspection.test.other.JavaBarImpl()

abstract class InheritedJavaBarImplJSpecify : com.xemantic.kotlin.introspection.test.other.JavaBarImplJSpecify()

abstract class InheritedJavaBarImplDisagreeing : com.xemantic.kotlin.introspection.test.other.JavaBarImplDisagreeing()

abstract class InheritedJavaBarImplBottom : com.xemantic.kotlin.introspection.test.other.JavaBarImplBottom()

abstract class InheritedJavaNullableFirstBar : com.xemantic.kotlin.introspection.test.other.JavaNullableFirstBar()

abstract class KotlinBarJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBarBase(), com.xemantic.kotlin.introspection.test.other.JavaNotNullBar

// The generic methods of a Java class taking their type variables
abstract class InheritedJavaTypeVariables : com.xemantic.kotlin.introspection.test.other.JavaTypeVariables()

// An overload of the sort(T) of a Java superclass, of the same signature as rendered, but of another bound of its type parameter
class NotNullCharSequenceSorter : com.xemantic.kotlin.introspection.test.other.JavaNotNullSortBase() {
    fun <T : CharSequence> sort(x: T) {}
}

// An overload of the same signature as rendered, bounded by a type parameter of its class
class NotNullClassBoundedSorter<X : CharSequence> : com.xemantic.kotlin.introspection.test.other.JavaNotNullSortBase() {
    fun <T : X> sort(x: T) {}
}

// The generic methods of a Java class, see JavaMethodTypeVariables
abstract class InheritedJavaMethodTypeVariables : com.xemantic.kotlin.introspection.test.other.JavaMethodTypeVariables()

// A property of another type than the getter of the Java superclass named like its synthetic property, unrelated to it
class KotlinIntTitle : com.xemantic.kotlin.introspection.test.other.JavaTitled() {
    val title: Int = 0
}

// The methods of a Java class named with $
abstract class InheritedJavaDollarNames : com.xemantic.kotlin.introspection.test.other.JavaDollarNames()

// A Java class extending the Kotlin class joining bar(String) with bar(@NotNull String), see KotlinBarJoin
abstract class InheritedJavaBarKotlinJoinBottom : com.xemantic.kotlin.introspection.test.other.JavaBarKotlinJoinBottom()

// A property of a subtype of the type the getter of the Java superclass named like its synthetic property returns, unrelated to it
class KotlinStringSubject : com.xemantic.kotlin.introspection.test.other.JavaTitled() {
    val subject: String = ""
}

// A type argument annotated not nullable, given by a Java class not marked for a type variable of a nullable bound
abstract class InheritedJavaNotNullArgument : com.xemantic.kotlin.introspection.test.other.JavaNotNullArgument()

// the abstract accept(String) of a Java class is not implemented by the body of the Kotlin interface, merged with it
abstract class InheritedConsumerDefaultStringAcceptorJavaAbstractAcceptorJoin :
    java.util.function.Consumer<String>, DefaultStringAcceptor,
    com.xemantic.kotlin.introspection.test.other.JavaAbstractStringAcceptor()

interface StringApplier {
    fun apply(x: String): String
}

// the apply(String) of the Java class, declared first, is merged with both the others: one member, of the Kotlin types
abstract class JavaStringApplierNullableFunctionApplierJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringApplier(), java.util.function.Function<String?, String?>, StringApplier

abstract class JavaStringApplierNullableFunctionApplierJoinSubclass : JavaStringApplierNullableFunctionApplierJoin()

// which a class two levels below inherits, also next to the Kotlin interface named again
abstract class InheritedStringApplierJavaStringApplierNullableFunctionApplierJoinSubclass :
    StringApplier, JavaStringApplierNullableFunctionApplierJoinSubclass()

// the accept(s: String?) the Java interface joins with the accept of Consumer<String> stays apart from the accept(s: String) of a body
abstract class InheritedDefaultStringAcceptorJavaConsumerNullableStringAcceptorJoin :
    DefaultStringAcceptor, com.xemantic.kotlin.introspection.test.other.JavaConsumerNullableStringAcceptorJoin

// K2 picks the apply of Function<String?, String>, taking String?, of the three merged with the apply(String) of the Java class
abstract class InheritedJavaStringApplierHalfNullableFunctionApplierJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringApplier(), java.util.function.Function<String?, String>, StringApplier

// the one member of the join stays one next to the Kotlin interface named again before it
abstract class InheritedStringApplierJavaStringApplierNullableFunctionApplierJoin :
    StringApplier, JavaStringApplierNullableFunctionApplierJoin()

// the join picks the apply(x: String) of the Kotlin interface, taking no null, which a subclass merges with the apply(x: String)
// of another Kotlin interface, though of a less specific return type, unlike the apply of Function<String?, String>, picked by
// InheritedJavaStringApplierHalfNullableFunctionApplierJoin (#374)
abstract class CharSequenceApplierJavaStringApplierNullableFunctionApplierJoin :
    CharSequenceApplier, JavaStringApplierNullableFunctionApplierJoin()

// the join merges also the apply(x: String?) of NullableStringApplier, which a subclass inherits as part of the one member,
// though not merged with the apply(x: String) of StringApplier on its own (#374)
abstract class JavaStringApplierNullableFunctionApplierNullableApplierJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringApplier(), java.util.function.Function<String?, String?>,
    StringApplier, NullableStringApplier

abstract class StringApplierJavaStringApplierNullableFunctionApplierNullableApplierJoin :
    StringApplier, JavaStringApplierNullableFunctionApplierNullableApplierJoin()

// the apply of the Java class, annotated nullable, is merged with the one of Function<String?, String?>, not with the apply(x: String)
// of CharSequenceApplier, which stays apart, also below the join, next to a Kotlin member taking a nullable type (#374)
abstract class JavaNullableAnnotatedStringApplierNullableFunctionCharSequenceApplierJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableAnnotatedStringApplier(), java.util.function.Function<String?, String?>,
    CharSequenceApplier

abstract class NullableStringApplierJavaNullableAnnotatedStringApplierNullableFunctionCharSequenceApplierJoin :
    NullableStringApplier, JavaNullableAnnotatedStringApplierNullableFunctionCharSequenceApplierJoin()

interface DefaultStringApplier {
    fun apply(x: String): String = x
}

// but the join merges only the members of its own supertypes: the one of another Kotlin interface stays apart
// from the apply(String?) of Function<String?, String>
abstract class InheritedDefaultStringApplierJavaStringApplierHalfNullableFunctionApplierJoin :
    DefaultStringApplier, InheritedJavaStringApplierHalfNullableFunctionApplierJoin()

// and so does the one of another Kotlin interface taking no null, of no body, while the apply(x: String) of StringApplier,
// merged by the join, is no member of its own (#374)
abstract class CharSequenceApplierJavaStringApplierHalfNullableFunctionApplierJoin :
    CharSequenceApplier, InheritedJavaStringApplierHalfNullableFunctionApplierJoin()

// unlike the apply(x: String?) of another Kotlin interface, merged with the member the join picks, also with the apply(x: String)
// of StringApplier, merged by the join (#374)
abstract class NullableStringApplierJavaStringApplierHalfNullableFunctionApplierJoin :
    NullableStringApplier, InheritedJavaStringApplierHalfNullableFunctionApplierJoin()

// the apply(String?) of Function<String?, String?> stays apart, as the Java class is declared after the Kotlin interface
abstract class StringApplierJavaStringApplierNullableFunctionJoin :
    StringApplier, com.xemantic.kotlin.introspection.test.other.JavaStringApplier(), java.util.function.Function<String?, String?>

// and so it does below, next to the Kotlin interface named again
abstract class InheritedStringApplierStringApplierJavaStringApplierNullableFunctionJoin :
    StringApplier, StringApplierJavaStringApplierNullableFunctionJoin()

// The arrays of Java, also of a vararg parameter, merged with the ones of Kotlin members, invariant, projected, or vararg ones (#337)
interface StringVarargAcceptor {
    fun acceptAll(vararg values: String)
}

interface StringArrayAcceptor {
    fun acceptAll(values: Array<String>)
}

interface OutStringArrayAcceptor {
    fun acceptAll(values: Array<out String>)
}

interface VarargAcceptor<T> {
    fun acceptAll(vararg values: T)
}

abstract class JavaVarargStringVarargAcceptorJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringVarargAcceptor(), StringVarargAcceptor

abstract class StringVarargAcceptorJavaVarargJoin :
    StringVarargAcceptor, com.xemantic.kotlin.introspection.test.other.JavaStringVarargAcceptor()

abstract class JavaVarargStringArrayAcceptorJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringVarargAcceptor(), StringArrayAcceptor

abstract class JavaArrayStringVarargAcceptorJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor(), StringVarargAcceptor

abstract class OutStringArrayAcceptorJavaArrayJoin :
    OutStringArrayAcceptor, com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor()

abstract class GenericVarargAcceptorJavaVarargJoin :
    VarargAcceptor<String>, com.xemantic.kotlin.introspection.test.other.JavaStringVarargAcceptor()

// The members of a Java interface, a Kotlin interface, and a Java class, each winning over the next one, in a circle (#337)
abstract class JavaInterfaceGenericAcceptorJavaClassJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringAcceptorInterface, GenericAcceptor<String>,
    com.xemantic.kotlin.introspection.test.other.JavaStringAcceptor()

// A Kotlin member taking a mutable collection, implemented by a Java class, or merged with the method of a Java class (#337)
interface MutableIntCollectionAdder {
    fun addAll2(c: MutableCollection<Int>): Boolean
}

interface OutMutableIntCollectionAdder {
    fun addAll2(c: MutableCollection<out Int>): Boolean
}

abstract class JavaMutableIntCollectionAdderSubclass : com.xemantic.kotlin.introspection.test.other.JavaMutableIntCollectionAdder()

abstract class JavaIntegerOutMutableCollectionAdderJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerCollectionAdder(), OutMutableIntCollectionAdder

abstract class OutMutableCollectionAdderJavaIntegerJoin :
    OutMutableIntCollectionAdder, com.xemantic.kotlin.introspection.test.other.JavaIntegerCollectionAdder()

// A nullable type argument given to a Java class, no platform type, next to a Kotlin member taking a type which is not nullable (#337)
abstract class NullableStringJavaTypedAcceptorJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAcceptor<String?>(), StringAcceptor

abstract class StringAcceptorNullableJavaTypedJoin :
    StringAcceptor, com.xemantic.kotlin.introspection.test.other.JavaTypedAcceptor<String?>()

// A nullable type argument within a vararg, or a collection, of a Java class, next to a Kotlin member taking the type not nullable (#337)
abstract class StringVarargAcceptorNullableJavaTypedJoin : StringVarargAcceptor, com.xemantic.kotlin.introspection.test.other.JavaTypedVarargAcceptor<String?>()

abstract class NullableJavaTypedStringVarargAcceptorJoin : com.xemantic.kotlin.introspection.test.other.JavaTypedVarargAcceptor<String?>(), StringVarargAcceptor

abstract class OutMutableCollectionAdderNullableJavaTypedJoin : OutMutableIntCollectionAdder, com.xemantic.kotlin.introspection.test.other.JavaTypedCollectionAdder<Int?>()

// A nullable array given to a Java class next to a Java vararg method, one member (#337)
abstract class NullableArrayJavaTypedVarargInterfaceJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAcceptor<Array<String>?>(), com.xemantic.kotlin.introspection.test.other.JavaStringVarargAcceptInterface

// A nullable type argument given to a Java interface, next to a member of its JVM signature, and one of another (#337)
abstract class AbstractStringAcceptor {
    abstract fun accept(s: String)
}

abstract class NullableJavaTypedInterfaceRedeclaredAcceptorJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAcceptorInterface<String?>, AbstractStringAcceptor(), com.xemantic.kotlin.introspection.test.other.JavaRedeclaringGenericAcceptor

// A type parameter annotated not null, given a nullable type argument, merged with a Kotlin member (#337)
interface StringPairPutter {
    fun put2n(a: String, b: String)
}

abstract class NullableJavaNotNullTypedPutterJoin : com.xemantic.kotlin.introspection.test.other.JavaNotNullTypedPutter<String?>(), StringPairPutter

// Five nested collection types of a Java method, merged with a Kotlin member taking the mutable map of them (#337)
interface NestedMutableMapTaker {
    fun big(m: MutableMap<List<List<String>>, List<List<String>>>)
}

abstract class JavaNestedMapTakerJoin : com.xemantic.kotlin.introspection.test.other.JavaNestedMapTaker(), NestedMutableMapTaker

// A hidden member between the ones of a Java interface and of a Java class, winning over each other in a circle (#337)
interface HiddenStringAcceptor {
    @Deprecated("Hidden", level = DeprecationLevel.HIDDEN)
    fun accept(s: String)
}

abstract class JavaInterfaceHiddenAcceptorJavaClassJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringAcceptorInterface, HiddenStringAcceptor, com.xemantic.kotlin.introspection.test.other.JavaStringAcceptor()

// Members winning over each other in a circle, next to one of a less specific return type, declared first (#337)
interface AnyGetter {
    fun get2(k: String): Any
}

interface TypedGetter<T> {
    fun get2(t: T): String
}

abstract class AnyGetterJavaInterfaceTypedGetterJavaClassJoin :
    AnyGetter, com.xemantic.kotlin.introspection.test.other.JavaStringGetterInterface, TypedGetter<String>, com.xemantic.kotlin.introspection.test.other.JavaStringGetter()

// A collection, or an array, of Java annotated nullable itself, next to a Kotlin member taking the one which is not nullable (#337)
interface TypedFeeder<T> {
    fun feed1(a: T)
}

interface OutMutableStringListFeederJavaNullableListJoin : TypedFeeder<MutableList<out String>>, com.xemantic.kotlin.introspection.test.other.JavaNullableListFeeder

abstract class GenericVarargAcceptorJavaNullableArrayJoin : VarargAcceptor<String>, com.xemantic.kotlin.introspection.test.other.JavaNullableArrayAcceptor()

// A Java vararg of a nullable array given for its type parameter, next to a Kotlin member taking an array of arrays (#337)
interface TypedAllAcceptor<T> {
    fun acceptAll(a: T)
}

abstract class NullableArrayJavaVarargArrayOfArraysJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedVarargAcceptorInterface<Array<String>?>, VarargAcceptor<Array<String>?>, TypedAllAcceptor<Array<Array<String>>>

// A Java vararg of elements annotated not null, a Java member given an array of nullable elements, and a Kotlin vararg, joined (#337)
abstract class OpenStringVarargAcceptor {
    open fun acceptAll(vararg values: String) {}
}

abstract class NotNullJavaVarargNullableArrayOpenVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringVarargAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<String?>>, OpenStringVarargAcceptor()

abstract class NotNullVarargArrayVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullTypedVarargAcceptorInterface<String?>,
    TypedAllAcceptor<Array<String?>>, VarargAcceptor<String>

abstract class InheritedJavaNotNullVarargArrayVarargJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullVarargArrayVarargJoinSubclass()

// A Java vararg of elements annotated not null, merged with a Kotlin generic vararg naming it (#337)
abstract class NotNullJavaVarargGenericVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringVarargAcceptInterface, VarargAcceptor<String>

// A Java vararg of nullable elements, merged with a projected array of nullable elements, next to an array of another nullability (#337)
abstract class OutNullableArrayStringArrayNullableJavaVarargJoin :
    TypedAllAcceptor<Array<out String?>>, StringArrayAcceptor,
    com.xemantic.kotlin.introspection.test.other.JavaNullableTypedVarargAcceptorInterface<String?>

abstract class NullableJavaVarargOutNullableArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableTypedVarargAcceptorInterface<String?>, TypedAllAcceptor<Array<out String?>>

// A Java vararg of elements annotated not null next to a hidden member taking an array of nullable elements, of its JVM signature (#337)
interface HiddenNullableArrayAcceptor {
    @Deprecated("Hidden", level = DeprecationLevel.HIDDEN)
    fun acceptAll(a: Array<String?>) {}
}

abstract class NotNullJavaVarargHiddenNullableArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringVarargAcceptInterface, HiddenNullableArrayAcceptor

// A Kotlin vararg, a hidden member taking an array of nullable elements, and a Java vararg of elements annotated not null (#337)
abstract class StringVarargHiddenNullableArrayNotNullJavaVarargJoin :
    StringVarargAcceptor, HiddenNullableArrayAcceptor, com.xemantic.kotlin.introspection.test.other.JavaNotNullTypedVarargAcceptorInterface<String>

// A Java array, a Java member given an array of nullable elements, and a Kotlin member taking an array, merged through the first one (#337)
abstract class JavaArrayNullableArrayStringArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor(),
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<String?>>, StringArrayAcceptor

// A Java vararg of elements annotated not null, a hidden member taking an array of nullable elements, and a Java vararg merged with both (#337)
abstract class NotNullJavaVarargHiddenNullableArrayJavaVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringVarargAcceptInterface, HiddenNullableArrayAcceptor,
    com.xemantic.kotlin.introspection.test.other.JavaStringVarargAcceptor()

// A Java array of nullable elements merged with a Kotlin member taking a projected one, next to arrays of elements which are not nullable (#337)
interface OutNullableStringArrayAcceptor {
    fun acceptAll(values: Array<out String?>)
}

interface HiddenStringVarargAcceptor {
    @Deprecated("Hidden", level = DeprecationLevel.HIDDEN)
    fun acceptAll(vararg values: String) {}
}

abstract class JavaNullableElementArrayStringArrayOutNullableArrayHiddenJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableElementArrayAcceptor(), TypedAllAcceptor<Array<String>>,
    OutNullableStringArrayAcceptor, HiddenStringVarargAcceptor

// A Java interface member given a projected array declared before a Java vararg of a Java class merged with it, and after it (#337)
abstract class OutNullableArrayJavaTypedVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<out String?>>,
    com.xemantic.kotlin.introspection.test.other.JavaTypedVarargAcceptor<String?>()

abstract class JavaTypedVarargOutNullableArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedVarargAcceptor<String?>(),
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<out String?>>

// A Java interface member given an array of nullable elements, then a Java array merged with a Java vararg of elements annotated not null (#337)
abstract class OutNullableArrayJavaArrayNotNullJavaVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<out String?>>,
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaNotNullTypedVarargAcceptor<String?>()

// A Kotlin vararg merged with a Java array, and a Java member given an array, grouped apart from them (#337)
abstract class OpenVarargJavaArrayTypedAllJoin :
    OpenStringVarargAcceptor(), com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<String>>

// A hidden Kotlin vararg, a Java vararg of a type parameter annotated not null, and a Java array of elements annotated nullable (#337)
abstract class HiddenVarargNotNullJavaVarargNullableElementArrayJoin :
    HiddenStringVarargAcceptor, com.xemantic.kotlin.introspection.test.other.JavaNotNullTypedVarargAcceptorInterface<String?>,
    com.xemantic.kotlin.introspection.test.other.JavaNullableElementNotNullArrayAcceptor()

// Java arrays of a type parameter given String?, and a Java vararg of elements annotated nullable, below a Java subclass (#337)
abstract class TypedArrayNullableVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedArrayAcceptInterface<String?>,
    com.xemantic.kotlin.introspection.test.other.JavaNullableStringVarargAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedArrayAcceptor<String?>()

abstract class InheritedJavaTypedArrayNullableVarargJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaTypedArrayNullableVarargJoinSubclass()

// A Kotlin generic member of a projected array, a Java array of elements annotated nullable, and a Kotlin projected array (#337)
interface OutTypedArrayAcceptor<T> {
    fun acceptAll(a: Array<out T>)
}

abstract class OpenOutNullableStringArrayAcceptor {
    open fun acceptAll(values: Array<out String?>) {}
}

abstract class OutTypedArrayNullableElementArrayOpenOutNullableArrayJoin :
    OutTypedArrayAcceptor<String>, com.xemantic.kotlin.introspection.test.other.JavaNullableElementNotNullArrayAcceptInterface,
    OpenOutNullableStringArrayAcceptor()

// A Java member given a nullable array, a Kotlin generic member of a projected array, listed apart, and a Java array (#337)
abstract class NullableArrayOutTypedArrayJavaArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<String>?>, OutTypedArrayAcceptor<String>,
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor()

// A Java member given a projected array of nullable elements, a hidden member taking a nullable array, and a Java vararg (#337)
interface HiddenNullableStringArrayAcceptor {
    @Deprecated("Hidden", level = DeprecationLevel.HIDDEN)
    fun acceptAll(a: Array<String>?)
}

abstract class OutNullableArrayHiddenNullableArrayNullableJavaVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<out String?>>, HiddenNullableStringArrayAcceptor,
    com.xemantic.kotlin.introspection.test.other.JavaNullableTypedVarargAcceptor<String?>()

// A Java array annotated nullable, a hidden member taking an array of nullable elements, a Java array of elements annotated not null (#337)
abstract class NullableArrayHiddenNullableArrayNotNullElementArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableArrayAcceptInterface, HiddenNullableArrayAcceptor,
    com.xemantic.kotlin.introspection.test.other.JavaNotNullElementArrayAcceptor(),
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<out String?>>

// A Java vararg of a type parameter annotated not null, a Java array annotated nullable, a Java class given an array, a Kotlin vararg (#337)
abstract class NotNullJavaVarargNullableArrayTypedAllJavaClassGenericVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullTypedVarargAcceptorInterface<String?>,
    com.xemantic.kotlin.introspection.test.other.JavaNullableArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptor<Array<String?>>(), VarargAcceptor<String>

// A Kotlin generic vararg given String, a Java vararg, and a Java vararg of a nullable type argument, all of Object[] but the second (#337)
abstract class OpenTypedVarargAcceptor<T> {
    open fun acceptAll(vararg values: T) {}
}

abstract class GenericVarargJavaVarargNullableJavaTypedVarargJoin :
    VarargAcceptor<String>, com.xemantic.kotlin.introspection.test.other.JavaStringVarargAcceptAllInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedVarargAcceptorInterface<String?>

abstract class OpenGenericVarargNullableJavaTypedVarargJavaVarargGenericVarargJoin :
    OpenTypedVarargAcceptor<String>(), com.xemantic.kotlin.introspection.test.other.JavaTypedVarargAcceptorInterface<String?>,
    com.xemantic.kotlin.introspection.test.other.JavaStringVarargAcceptAllInterface, VarargAcceptor<String>

// A hidden member taking an array, next to a Java array of elements annotated nullable (#337)
interface HiddenStringArrayAcceptor {
    @Deprecated("Hidden", level = DeprecationLevel.HIDDEN)
    fun acceptAll(a: Array<String>) {}
}

abstract class HiddenArrayNullableElementArrayJoin :
    HiddenStringArrayAcceptor, com.xemantic.kotlin.introspection.test.other.JavaNullableElementNotNullArrayAcceptor()

// A Java interface member given a projected array reached through a Kotlin interface, before a Java vararg merged with it (#337)
interface KotlinOutNullableArrayTypedAllAcceptor : com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<out String?>>

abstract class IndirectOutNullableArrayJavaTypedVarargJoin :
    KotlinOutNullableArrayTypedAllAcceptor, com.xemantic.kotlin.introspection.test.other.JavaTypedVarargAcceptor<String?>()

// A Java array annotated not null, a Java vararg of elements annotated not null, and an open Kotlin member of their JVM signature (#337)
abstract class NotNullArrayNotNullVarargOpenOutNullableArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringVarargAcceptInterface, OpenOutNullableStringArrayAcceptor()

// A Java collection of a nullable type argument, a Kotlin mutable collection, and a projected one of nullable elements (#337)
interface OutNullableMutableIntCollectionAdder {
    fun addAll2(c: MutableCollection<out Int?>): Boolean
}

abstract class NullableJavaTypedCollectionMutableIntOutNullableJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedCollectionAdder<Int?>(), MutableIntCollectionAdder, OutNullableMutableIntCollectionAdder

// A Java array merged with a Kotlin generic member given a projected array (#337)
abstract class JavaArrayOutArrayTypedAllJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor(), TypedAllAcceptor<Array<out String>>

// A Java array of nullable elements merged with a Java vararg, below a Java subclass of the class joining them (#368)
abstract class NullableElementArrayJavaTypedVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableElementNotNullArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedVarargAcceptor<String>()

abstract class InheritedJavaNullableElementArrayTypedVarargJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaNullableElementArrayTypedVarargJoinSubclass()

// A Java vararg of elements annotated not null merged with a Kotlin member taking an array, next to a Java member kept apart (#368)
abstract class NotNullJavaVarargStringArrayNullableTypedArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringVarargAcceptInterface, StringArrayAcceptor,
    com.xemantic.kotlin.introspection.test.other.JavaTypedArrayAcceptInterface<String?>

// A hidden member taking an array, next to a Java member given an array of nullable elements, kept apart (#368)
abstract class HiddenArrayNullableArrayTypedAllJoin :
    HiddenStringArrayAcceptor, com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<String?>>

// A Java collection, and a Java array, of platform elements, implementing a Kotlin member taking nullable ones (#368)
abstract class JavaIntegerCollectionOutNullableMutableCollectionJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerCollectionAdder(), OutNullableMutableIntCollectionAdder

abstract class JavaArrayOutNullableArrayTypedAllJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor(), TypedAllAcceptor<Array<out String?>>

// A Java array of platform elements declared before an open Kotlin member taking an array of nullable elements (#368)
abstract class OpenNullableStringArrayAcceptor {
    open fun acceptAll(values: Array<String?>) {}
}

abstract class NotNullArrayOpenNullableArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullArrayAcceptInterface, OpenNullableStringArrayAcceptor()

// A Java member given an array of elements which are not nullable, kept apart from a Java vararg of nullable ones,
// below a Java subclass of the class joining them (#368)
abstract class NotNullArrayTypedAllNullableJavaVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<String>?>,
    com.xemantic.kotlin.introspection.test.other.JavaNullableTypedVarargAcceptor<String>()

abstract class InheritedJavaNotNullArrayTypedAllNullableVarargJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullArrayTypedAllNullableVarargJoinSubclass()

// A Java vararg and arrays merged with a Java array, and a Java member given an array kept apart from them,
// below a Java subclass of the class joining them (#368)
abstract class NotNullVarargNullableArrayOutNullableTypedAllJavaArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringVarargAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaNullableArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<out String?>>,
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor()

abstract class InheritedJavaNotNullVarargOutNullableTypedAllJavaArrayJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullVarargOutNullableTypedAllJavaArrayJoinSubclass()

// A Java array of platform elements declared before a Java vararg of a type parameter annotated not null,
// merged with an open Kotlin member taking a projected array (#368)
abstract class NotNullArrayNotNullTypedVarargOpenOutNullableArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaNotNullTypedVarargAcceptorInterface<String>, OpenOutNullableStringArrayAcceptor()

// The same, given the array through a Java interface passing its type parameter on, or by one annotating its elements (#368)
abstract class MidNotNullArrayTypedAllNullableJavaVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorMidInterface<Array<String>?>,
    com.xemantic.kotlin.introspection.test.other.JavaNullableTypedVarargAcceptor<String>()

abstract class InheritedJavaMidNotNullArrayTypedAllNullableVarargJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaMidNotNullArrayTypedAllNullableVarargJoinSubclass()

abstract class AnnotatedNotNullArrayTypedAllNullableJavaVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullElementArrayTypedAllAcceptorInterface,
    com.xemantic.kotlin.introspection.test.other.JavaNullableTypedVarargAcceptor<String>()

abstract class InheritedJavaAnnotatedNotNullArrayTypedAllNullableVarargJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaAnnotatedNotNullArrayTypedAllNullableVarargJoinSubclass()

// The same, the array annotated by a Java interface giving it to a nested one (#388)
abstract class AnnotatedNotNullArrayNestedTypedAllNullableJavaVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullElementArrayNestedTypedAllAcceptorInterface,
    com.xemantic.kotlin.introspection.test.other.JavaNullableTypedVarargAcceptor<String>()

abstract class InheritedJavaAnnotatedNotNullArrayNestedTypedAllNullableVarargJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaAnnotatedNotNullArrayNestedTypedAllNullableVarargJoinSubclass()

// A Java interface member given a projected array, or a Java vararg, before a Java class member of the same form,
// of other types, implementing it (#388)
abstract class OutNullableArrayTypedAllJavaNotNullArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<out String?>>,
    com.xemantic.kotlin.introspection.test.other.JavaNotNullArrayAcceptor()

abstract class NotNullJavaVarargJavaVarargJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringVarargAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaStringVarargAcceptor()

// A Java interface array of elements annotated nullable before a Java class array of platform elements, and a Java interface
// given an array of platform elements by a Java interface, before the one a Kotlin class gives an array of nullable ones (#388)
abstract class NullableElementArrayJavaArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableElementArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor()

abstract class JavaGivenArrayNullableArrayTypedAllJavaArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayTypedAllAcceptorInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorInterface<Array<String?>>,
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor()

// The same, the Java interface reached twice through a Java interface passing its type parameter on,
// or first through a Kotlin interface giving it an array of nullable elements, then through a Java interface (#388)
abstract class JavaGivenArrayMidNullableArrayMidNotNullArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayMidTypedAllAcceptorInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorMidInterface<Array<String?>>,
    com.xemantic.kotlin.introspection.test.other.JavaNotNullArrayTypedAllAcceptor()

interface NullableArrayMidTypedAllAcceptor : com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorMidInterface<Array<String?>>

abstract class NullableArrayMidJavaNullableArrayNullableArrayTypedAllJoin :
    NullableArrayMidTypedAllAcceptor, com.xemantic.kotlin.introspection.test.other.JavaNullableArrayTypedAllAcceptorInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptor<Array<String?>>()

// A Java interface array of elements annotated nullable before an open Kotlin member taking a projected array,
// below a Java subclass of the join (#388)
abstract class NullableElementArrayOpenOutNullableArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableElementArrayAcceptInterface, OpenOutNullableStringArrayAcceptor()

abstract class InheritedJavaNullableElementArrayOpenOutNullableArrayJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaNullableElementArrayOpenOutNullableArrayJoinSubclass()

// A Java interface member taking a list before an open Kotlin member of its JVM signature, below a Java subclass of the join (#388)
abstract class OpenIntListTaker {
    open fun take(values: List<Int>) {}
}

abstract class JavaIntegerListOpenIntListJoin : com.xemantic.kotlin.introspection.test.other.JavaIntegerListTaker, OpenIntListTaker()

abstract class InheritedJavaIntegerListOpenIntListJoinSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerListOpenIntListJoinSubclass()

// The same, the Java class given the projected array of the elements the Java interface annotates nullable (#388)
abstract class NullableElementArrayOutNullableArrayTypedAllJavaClassJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNullableElementArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptor<Array<out String?>>()

// The members of unrelated interfaces merged, naming a parameter differently, which kotlinc lets no call name,
// "named argument is prohibited for parameter with an ambiguous name", but the ones they agree on (#364)
interface GenericRenamedPutJoin : GenericPut<Int>, GenericRenamedPut<Int>

interface RenamedKeyPut2<K, V> {
    fun put(q: K, v: V): String
}

interface AmbiguousKeyPut2Join : Put2<Int, String>, RenamedKeyPut2<Int, String>

// also next to a hidden member merged with them, which the compiler does not pick, or one of an internal interface,
// which a class exposing it lists as its own
interface GenericHiddenPrimitivePutJoin : GenericPut<Int>, HiddenPrimitivePut

internal interface InternalRenamedFace {
    fun f(i: Int): Int
}

interface VisibleRenamedFace {
    fun f(v: Int): Int
}

@Suppress("EXPOSED_SUPER_INTERFACE")
interface InternalVisibleRenamedFaceJoin : InternalRenamedFace, VisibleRenamedFace

// and so a Java method implementing them, which kotlinc names after them where they agree, so that put(1, v = "") compiles
abstract class BoxedJavaAmbiguousKeyPut2Impl : com.xemantic.kotlin.introspection.test.other.JavaBoxedAmbiguousKeyPut2()

// The put(Integer) of a Java class implementing GenericPut<@NotNull Integer>, a JVM method of its own next to the put(t: T)
// of GenericDefaultPut<Int>, of the same Kotlin signature, which a concrete subclass cannot join,
// "inherited platform declarations clash" of put(p0: Int) and put(t: Int) (#364)
abstract class BoxedJavaNotNullIntegerPutIntDefaultPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedNotNullIntegerPut(), GenericDefaultPut<Int>

// A Kotlin class exposing an internal supertype, which only a suppressed error allows, inherits its members as its own (#364)
internal interface InternalExposedMembers {
    fun f(): Int
    fun g(): Int = 1
}

@Suppress("EXPOSED_SUPER_INTERFACE")
abstract class InternalExposedMembersExposing : InternalExposedMembers

abstract class InternalExposedMembersExposingSub : InternalExposedMembersExposing()

// The members of a public interface, which an internal one gives bodies, of a Java interface extending the latter,
// declaring one abstract again, and giving another one a default of its own, so that a concrete subclass
// has to implement the former, "does not implement abstract member: fun g(): Int", as kotlinc 2.4.21 tells (#390)
interface ReabstractedFace {
    fun f(): Int
    fun g(): Int
    fun h(): Int
}

internal interface InternalDefaultOverridingFace : ReabstractedFace {
    override fun f(): Int = 2
    override fun g(): Int = 2
    override fun h(): Int = 2
}

abstract class JavaReabstractedInternalDefaultsSub :
    com.xemantic.kotlin.introspection.test.other.JavaImplementingReabstractingInternalDefaultsFace()

// The properties of an internal interface joined by a Java class with the accessors of its Java superclass,
// which kotlinc 2.4.21 reads as the properties, not as the accessors, `x.getPd()` an unresolved reference,
// implemented when either has a body, "pd" of a body over an abstract getPd(), final when the Java getter is (#390)
internal interface InternalJoinedProperties {
    val pd: Int get() = 1
    var vd: Int
        get() = 1
        set(v) {}
    val pa: Int
    val pf: Int get() = 1
}

abstract class JavaJoiningGettersInternalPropertiesSub :
    com.xemantic.kotlin.introspection.test.other.JavaJoiningGettersInternalProperties()

// but not a private property, which joins nothing, kotlinc calling the getter, `x.getPd()`, also as the synthetic property `pd`
interface PrivateJoinedProperty {
    private val pd: Int get() = 1
}

abstract class JavaJoiningGettersPrivatePropertySub :
    com.xemantic.kotlin.introspection.test.other.JavaJoiningGettersPrivateProperty()

// nor a property joined so by a Kotlin class, whose getter kotlinc still calls, `x.getPd()`, next to the property
interface PublicJoinedProperty {
    val pd: Int get() = 1
}

abstract class KotlinJoiningGetters : com.xemantic.kotlin.introspection.test.other.JavaJoinedGetters(), PublicJoinedProperty

// also of an internal interface, whose property the class exposes, open, as kotlinc 2.4.21 tells
internal interface InternalKotlinJoinedProperty {
    val pd: Int get() = 1
}

@Suppress("EXPOSED_SUPER_INTERFACE")
abstract class KotlinJoiningGettersInternalProperty :
    com.xemantic.kotlin.introspection.test.other.JavaJoinedGetters(), InternalKotlinJoinedProperty

// nor with a package-private getter of another package, which leaves the property inaccessible,
// "cannot access 'val pd': it is package-private" (#390)
internal interface InternalPackagePrivateJoinedProperty {
    val pd: Int get() = 1
}

abstract class JavaJoiningPackagePrivateGettersInternalPropertySub :
    com.xemantic.kotlin.introspection.test.other.JavaJoiningPackagePrivateGettersInternalProperty()

// The member of a package-private Java class, which an internal Kotlin class extends, public on the JVM, but not nameable,
// inherited from the public Java class extending the latter (#390)
@Suppress("EXPOSED_SUPER_CLASS")
internal abstract class InternalOverPackagePrivate : JavaPackagePrivateBelowInternal()

abstract class JavaExtendingInternalOverPackagePrivateSub :
    com.xemantic.kotlin.introspection.test.other.JavaExtendingInternalOverPackagePrivate()

// and so a property of a protected setter, whose note goes on the line of its declaration, not of its setter (#390)
internal abstract class InternalExposedProtectedSetter {
    var p: Int = 0
        protected set
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class InternalExposedProtectedSetterExposing : InternalExposedProtectedSetter()

// The getV(): Int? of an internal class overriding the getV() of a Java class returning a platform type,
// which kotlinc reads x.getV() of the class exposing it by (#372)
internal open class InternalNullableGetterOverride : com.xemantic.kotlin.introspection.test.other.JavaBoxedAccessors() {
    override fun getV(): Int? = 0
}

@Suppress("EXPOSED_SUPER_CLASS")
open class InternalNullableGetterOverrideExposing : InternalNullableGetterOverride()

// and so a supertype deprecated as hidden, not part of the API either
@Deprecated("replaced", level = DeprecationLevel.HIDDEN)
interface HiddenExposedMembers {
    fun f(): Int
}

@Suppress("DEPRECATION_ERROR")
abstract class HiddenExposedMembersExposing : HiddenExposedMembers

// The members of an internal interface reached through a package-private Java interface, which a public Java class implements,
// inherited from the latter, as within it, so that a concrete subclass has to implement the abstract one (#364)
internal interface InternalFaceBelowPackagePrivate {
    fun f(): Int
    fun g(): Int = 1
}

abstract class JavaImplementingPackagePrivateInternalFaceSub :
    com.xemantic.kotlin.introspection.test.other.JavaImplementingPackagePrivateInternalFace()

// An abstract member deprecated as hidden, or an internal one, which a concrete subclass has to implement,
// though it cannot call it (#364)
abstract class HiddenAbstractMemberBase {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    abstract fun hid(x: Int): Int
    internal abstract fun ia(): String
    abstract fun visible(): Int
}

abstract class HiddenAbstractMemberSub : HiddenAbstractMemberBase()

// but not once implemented
abstract class HiddenAbstractMemberImplemented : HiddenAbstractMemberBase() {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun hid(x: Int): Int = x
    override fun ia(): String = ""
}

// Overloads of an interface collapsing to one signature once given a type argument, h(t: T) given List<String> and h(t: List<String>),
// of the JVM signatures `h(Object)` and `h(List)`, which kotlinc 2.4.21 merges into one member, implemented by the default,
// only when joined with another supertype of the signature, a concrete subclass compiling then (#390)
interface HiddenCollapsedOverloads<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: List<String>): String = ""
}

abstract class HiddenCollapsedOverloadsMid : HiddenCollapsedOverloads<List<String>>

interface HiddenCollapsedOverloadsSide : HiddenCollapsedOverloads<List<String>>

abstract class HiddenCollapsedOverloadsJoin : HiddenCollapsedOverloadsMid(), HiddenCollapsedOverloadsSide

// but not along a single path, "does not implement abstract member: fun h(t: List<String>): String"
abstract class HiddenCollapsedOverloadsSub : HiddenCollapsedOverloadsMid()

// A body of a class overriding one of the overloads, h(t: X) given String, implementing both where a class joins them
// with another supertype of the signature, a concrete subclass compiling, unlike along a single path,
// "does not implement abstract member: fun h(t: String): String", as kotlinc 2.4.21 tells (#390)
interface HiddenAbstractOverloads<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: String): String
}

abstract class HiddenOverloadBodyMid<X> : HiddenAbstractOverloads<X> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(t: X): String = ""
}

interface HiddenStringFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: String): String
}

abstract class HiddenOverloadBodyJoin : HiddenOverloadBodyMid<String>(), HiddenStringFace

abstract class HiddenOverloadBodySub : HiddenOverloadBodyMid<String>()

// and so a default of a Java interface, `h(String)`, joined with the abstract overloads (#390)
abstract class HiddenAbstractOverloadsMid : HiddenAbstractOverloads<String>

abstract class HiddenOverloadsJavaDefaultJoin : HiddenAbstractOverloadsMid(), com.xemantic.kotlin.introspection.test.other.JavaStringDefaultFace

// and a body of a class overriding an abstract one of a class above it, h(t: X), declaring a default of an interface abstract again,
// "does not implement abstract base class member: fun h(t: X): String" when joined without the body (#390)
interface HiddenDefaultOverloads<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String = ""
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: String): String
}

abstract class HiddenReabstractedOverloadMid<X> : HiddenDefaultOverloads<X> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    abstract override fun h(t: X): String
}

abstract class HiddenReimplementedOverloadMid<X> : HiddenReabstractedOverloadMid<X>() {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(t: X): String = ""
}

abstract class HiddenReimplementedOverloadJoin : HiddenReimplementedOverloadMid<String>(), HiddenStringFace

abstract class HiddenReabstractedOverloadJoin : HiddenReabstractedOverloadMid<String>(), HiddenStringFace

// and a default of a Java interface overriding a generic hidden member, `h(String)`,
// joined with the member declared abstract again, h(t: X) given String, and an h(t: String) (#390)
interface HiddenGenericDefault<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String = ""
}

interface HiddenGenericReabstracted<X> : HiddenGenericDefault<X> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(t: X): String
}

abstract class HiddenReabstractedJavaDefaultJoin :
    HiddenGenericReabstracted<String>, HiddenStringFace, com.xemantic.kotlin.introspection.test.other.JavaStringDefaultOverride

// A default of a Java interface, `h(String)`, implementing a generic hidden member given String, `h(Object)`, which javac does not bridge,
// as the JVM method of a hidden member is synthetic, joined with the member, a concrete subclass compiling,
// unlike below a class declaring it abstract, "does not implement abstract base class member", as kotlinc 2.4.21 tells (#390)
interface HiddenGenericAbstract<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: T): String
}

abstract class HiddenGenericJavaDefaultJoin :
    HiddenGenericAbstract<String>, com.xemantic.kotlin.introspection.test.other.JavaStringDefaultOverAbstract

abstract class HiddenGenericAbstractStringClass : HiddenGenericAbstract<String> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    abstract override fun h(t: String): String
}

abstract class HiddenJavaDefaultBelowClass :
    HiddenGenericAbstractStringClass(), com.xemantic.kotlin.introspection.test.other.JavaStringDefaultOverAbstract

// A generic hidden property of a body declared abstract again given String, its getter `getP()String` abstract
// next to the bridge `getP()Object` of the class, which kotlinc 2.4.21 demands of a concrete subclass,
// "does not implement abstract base class member: val p: String" (#454)
abstract class HiddenOpenValBase<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    open val p: T get() = TODO()
}

abstract class HiddenValReabstracted : HiddenOpenValBase<String>() {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    abstract override val p: String
}

abstract class HiddenValReabstractedSub : HiddenValReabstracted()

// and so a method of a Java class, `h(java.util.List)`, implementing a generic hidden member given `java.util.List<String>`,
// `h(Object)`, though no visible member is listed in its place, as kotlinc 2.4.21 compiles a concrete subclass (#454)
abstract class HiddenGenericAbstractClass<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    abstract fun h(t: T): String
}

abstract class HiddenGenericJavaBodySub : com.xemantic.kotlin.introspection.test.other.JavaListBodyOverHiddenGeneric()

// but a default of a Java interface taking a boxed type, `h(Integer)`, never implements a hidden member taking a primitive one,
// `h(I)`, "does not implement abstract member: fun h(t: Int): String", as kotlinc 2.4.21 tells (#390)
interface HiddenIntFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: Int): String
}

abstract class HiddenIntJavaBoxedDefaultSub : com.xemantic.kotlin.introspection.test.other.JavaBoxedDefaultOverHiddenInt

// nor a default of a Java interface which a Java class below it declares abstract again,
// "does not implement abstract base class member", as kotlinc 2.4.21 tells (#390)
interface HiddenMutableListFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun h(t: MutableList<String>): String
}

abstract class HiddenJavaClassReabstractedSub : com.xemantic.kotlin.introspection.test.other.JavaListReabstractingClass()

interface HiddenAbstractArrayAcceptor {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun acceptAll(a: Array<String>)
}

// the hidden member which kotlinc picks of the ones merged with it, declared first, so that nothing is listed of the name
abstract class HiddenAbstractArrayJavaArrayJoin :
    HiddenAbstractArrayAcceptor, com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptInterface

// and a hidden abstract override of a member of a body of an interface, which no longer implements it (#364)
interface VisibleDefaultFace {
    fun vb(): Int = 1
}

interface HiddenReabstractedDefaultFace : VisibleDefaultFace {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun vb(): Int
}

abstract class HiddenReabstractedDefaultSub : HiddenReabstractedDefaultFace

// told of their own parts, without the deprecation, as internal abstract, a var as a var (#364, #390)
abstract class InternalAbstractNotesBase {
    @Deprecated("Use the suspend fun instead")
    internal abstract fun dep(): String
    internal abstract var count: Int
}

// A public member of the signature of an internal abstract one of another module, which does not override it,
// `ia()` next to `ia$<module>()` on the JVM, so that a call through the superclass fails, `AbstractMethodError` (#390)
abstract class PlainOverOtherModuleInternal : com.xemantic.kotlin.introspection.othermodule.InternalAbstractBase() {
    fun ia(): String = ""
}

// A member overriding one of another parameter name, joined with the member it overrides, or one of its own name,
// through other direct supertypes, which kotlinc lets no call name, as it counts the names of the members it overrides (#364)
interface RenamingRootFace {
    fun f(a: Int): Int
}

interface RenamingOtherFace {
    fun f(b: Int): Int
}

@Suppress("PARAMETER_NAME_CHANGED_ON_OVERRIDE")
interface RenamingOverrideFace : RenamingRootFace {
    override fun f(b: Int): Int
}

interface RenamingOverrideRootJoin : RenamingOverrideFace, RenamingRootFace

interface RenamingOverrideOtherJoin : RenamingOverrideFace, RenamingOtherFace

// unlike along a single path
interface RenamingOverrideSingleSub : RenamingOverrideFace

// but a member of a generic class, which the compiler substitutes, counts the names it overrides also along a single path (#425)
@Suppress("PARAMETER_NAME_CHANGED_ON_OVERRIDE")
interface RenamingGenericPut<T> : GenericPut<T> {
    override fun put(r: T): String
}

interface RenamingGenericPutSub : RenamingGenericPut<Int>

// like the member of a class given the type argument, which the compiler does not substitute
@Suppress("PARAMETER_NAME_CHANGED_ON_OVERRIDE")
interface RenamingIntPut : GenericPut<Int> {
    override fun put(r: Int): String
}

interface RenamingIntPutSub : RenamingIntPut

// An internal member of another module merged with a public one of its signature, which still names its parameter (#425)
abstract class InternalGenericPutJoin : com.xemantic.kotlin.introspection.othermodule.InternalGenericPut<Int>(), GenericPut<Int>

// but not the internal member overridden by the public one along a single path, so that put(x = 1) compiles (#425)
abstract class RenamingInternalIntPutSub : com.xemantic.kotlin.introspection.othermodule.RenamingInternalIntPut()

abstract class JavaNestedImplementingPackagePrivateInternalFaceSub :
    com.xemantic.kotlin.introspection.test.other.JavaNestedImplementingPackagePrivateInternalFace.Impl()

// The arrays and collections of platform elements a Java method takes, rendered as the widest type kotlinc accepts (#431)
abstract class JavaPlatformElementParametersSub : com.xemantic.kotlin.introspection.test.other.JavaPlatformElementParameters()

// A Java array of elements annotated not null of a Java interface, declared before a Java array of platform elements,
// whose types kotlinc takes (#431)
abstract class NotNullElementArrayInterfaceJavaArrayJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullElementArrayAcceptInterface,
    com.xemantic.kotlin.introspection.test.other.JavaStringArrayAcceptor()

// A Java interface reached along two paths, given Array<String> by Kotlin along the first one, and String[] by Java along the other (#431)
interface StringArrayTypedAllAcceptorMid : com.xemantic.kotlin.introspection.test.other.JavaTypedAllAcceptorMidInterface<Array<String>>

abstract class StringArrayTypedAllAcceptorMidJavaStringArrayJoin :
    StringArrayTypedAllAcceptorMid, com.xemantic.kotlin.introspection.test.other.JavaStringArrayTypedAllAcceptorInterface

// A Java class reached once, whose supertype Serializable is reached along two paths, of no type arguments (#470)
abstract class JavaSerializableListPutTwiceSub : com.xemantic.kotlin.introspection.test.other.JavaSerializableListPut.Twice()

// A Java interface reached along two paths, given String by Kotlin along both of them (#470)
interface StringGenericListPutA : com.xemantic.kotlin.introspection.test.other.JavaGenericListPut<String>

interface StringGenericListPutB : com.xemantic.kotlin.introspection.test.other.JavaGenericListPut<String>

abstract class StringGenericListPutDiamond : StringGenericListPutA, StringGenericListPutB

// A Java interface reached along two paths of different depths, given String directly along one,
// and passed on by type parameters along the other (#470)
interface GenericListPutMid<T> : com.xemantic.kotlin.introspection.test.other.JavaGenericListPut<T>

interface GenericListPutMidMid<T> : GenericListPutMid<T>

abstract class StringGenericListPutMidJoin : GenericListPutMid<String>, com.xemantic.kotlin.introspection.test.other.JavaGenericListPut<String>

abstract class StringGenericListPutMidMidJoin : GenericListPutMidMid<String>, GenericListPutMid<String>

abstract class JavaStringArrayListPutSub : com.xemantic.kotlin.introspection.test.other.JavaStringArrayListPut()

// An internal interface of another module given its type argument by Kotlin along the first path, through a Java interface,
// and by Java along the other one (#431)
interface InternalTypedArrayMid : com.xemantic.kotlin.introspection.test.other.JavaInternalTypedMidAcceptor<Array<String>>

abstract class InternalTypedArrayMidJavaStringArrayJoin :
    InternalTypedArrayMid, com.xemantic.kotlin.introspection.test.other.JavaInternalTypedStringArrayAcceptor

interface InternalTypedListMid : com.xemantic.kotlin.introspection.test.other.JavaInternalTypedMidAcceptor<List<Int>>

abstract class InternalTypedListMidJavaIntegerListJoin :
    InternalTypedListMid, com.xemantic.kotlin.introspection.test.other.JavaInternalTypedIntegerListAcceptor

// A type parameter used as definitely not nullable within a collection, given a platform type by Java, no platform type there (#431)
abstract class JavaIntegerDefinitelyNotNullPutSubclass : com.xemantic.kotlin.introspection.test.other.JavaIntegerDefinitelyNotNullPut()

// A Kotlin interface given a collection of arrays of an open class by a Java class (#441)
abstract class JavaObjectArrayListPutSubclass : com.xemantic.kotlin.introspection.test.other.JavaObjectArrayListPut()

abstract class JavaIntegerDefinitelyNotNullPutImplementation :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerDefinitelyNotNullPutInterface

interface NullableStringListTaker {
    fun take(a: List<String?>): String?
}

// a Java interface given a nullable type argument, joined with its Java implementation, taking it within a List,
// which stays a platform type
abstract class JavaListTakerImplementationJoin :
    com.xemantic.kotlin.introspection.test.other.JavaTypeListTaker<String?>,
    com.xemantic.kotlin.introspection.test.other.JavaTypeListTakerImplementation<String?>()

// merged with the Kotlin member named before the join, of the one member kotlinc implements (#429)
abstract class NullableStringListTakerJavaListTakerImplementationJoin :
    NullableStringListTaker, JavaListTakerImplementationJoin()

interface NotNullKeyNullableValueTaker {
    fun take(key: String, value: String?): String?
}

// a Java interface given another nullability per type parameter, joined with its Java implementation,
// taking the String given for its K as a platform type
abstract class JavaKeyValueTakerImplementationJoin :
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTakerImplementation<String, String>(),
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTaker<String, String?>

// merged with the Kotlin member named before the join, of the one member kotlinc implements (#429)
abstract class NotNullKeyNullableValueTakerJavaKeyValueTakerImplementationJoin :
    NotNullKeyNullableValueTaker, JavaKeyValueTakerImplementationJoin()

interface NotNullKeyValueTaker {
    fun take(key: String, value: String): String
}

// the String given for the K of the Java interface stays a platform type, the nullable value parameter still keeps
// the one member of the join apart from the not nullable Kotlin member named below it (#452)
abstract class JavaKeyValueTakerImplementationJoinNotNullKeyValueTaker :
    JavaKeyValueTakerImplementationJoin(), NotNullKeyValueTaker

// merged with the Kotlin member named below the join, the one member of the join taking the platform String given for the K (#452)
abstract class JavaKeyValueTakerImplementationJoinNotNullKeyNullableValueTaker :
    JavaKeyValueTakerImplementationJoin(), NotNullKeyNullableValueTaker

// a Java interface taking a String next to its type variable, joined with its implementation,
// whose Java subclass merges the one member with the Kotlin member it implements, of its String (#452)
abstract class JavaStringKeyTakerImplementationJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringKeyTakerImplementation<String>(),
    com.xemantic.kotlin.introspection.test.other.JavaStringKeyTaker<String?>

abstract class JavaStringKeyTakerJoinNotNullKeyNullableValueTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaStringKeyTakerJoinNotNullKeyNullableValueTaker()

interface NotNullKeyValueDefaultTaker {
    fun take(key: String, value: String): String = value
}

// a join of a Java class giving the types itself with its interface given nullable type arguments,
// whose Java subclass of a Java subclass implements NotNullKeyValueDefaultTaker, of the JVM signature of the Java method,
// merging them into one member (#452)
abstract class JavaStringKeyValueTakerNullableJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringKeyValueTaker(), com.xemantic.kotlin.introspection.test.other.JavaKeyValueTaker<String?, String?>

abstract class JavaStringKeyValueTakerNullableJoinSubclassDefaultTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaStringKeyValueTakerNullableJoinSubclassDefaultTaker()

abstract class JavaStringKeyValueTakerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringKeyValueTaker(),
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTaker<String, String?>

// and so is the one of the join of a Java class giving the types itself (#429)
abstract class NotNullKeyNullableValueTakerJavaStringKeyValueTakerJoin :
    NotNullKeyNullableValueTaker, JavaStringKeyValueTakerJoin()

// kept apart from the not nullable Kotlin member named below, though its take(String, String) is of the same JVM signature (#452)
abstract class JavaStringKeyValueTakerJoinNotNullKeyValueTaker :
    JavaStringKeyValueTakerJoin(), NotNullKeyValueTaker

interface NullableKeyValueTaker {
    fun take(key: String?, value: String?): String?
}

interface NotNullKeyValueCharSequenceTaker {
    fun take(key: String, value: String): CharSequence
}

// a join of a Java class annotating its strings not null with its interface given nullable type arguments,
// kept apart by kotlinc, whose Java subclass implementing NullableKeyValueTaker merges all three members into one,
// of the types of the Java method, the first one of the most specific return type (#468)
abstract class JavaNotNullStringKeyValueTakerNullableJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringKeyValueTaker(),
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTaker<String?, String?>

abstract class JavaNotNullStringKeyValueTakerNullableJoinNullableTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullStringKeyValueTakerNullableJoinNullableTaker()

// a join of a Java implementation with its interface, both of platform types, whose Java subclass implementing
// NotNullKeyValueCharSequenceTaker merges them into one member of its types, the join returning a platform type (#468)
abstract class JavaKeyValueTakerImplementationPlatformJoin :
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTakerImplementation<String, String>(),
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTaker<String, String>

abstract class JavaKeyValueTakerImplementationPlatformJoinCharSequenceTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTakerImplementationPlatformJoinCharSequenceTaker()

// the same one implementing NullableKeyValueTaker too, taking null of it, returning the CharSequence (#468)
abstract class JavaKeyValueTakerImplementationPlatformJoinCharSequenceNullableTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTakerImplementationPlatformJoinCharSequenceNullableTaker()

// the join of the Java implementation with JavaKeyValueTaker<String, String?> two Java classes below,
// the one member of the join taking null as its value, returning null (#468)
abstract class JavaKeyValueTakerImplementationJoinSubclassCharSequenceTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTakerImplementationJoinSubclassCharSequenceTaker()

// a String of the Java interface itself, next to the type variable given nullable by the join (#468)
abstract class JavaStringKeyTakerJoinCharSequenceTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaStringKeyTakerJoinCharSequenceTaker()

interface NullableListKeyValueTaker {
    fun take(key: List<String>?, value: List<String>?): List<String>
}

// a Java class annotating its lists not null, joined with nothing, whose Java subclass implements NullableListKeyValueTaker:
// kotlinc takes the Kotlin member, not the Java method of platform elements and mutability, taking null (#468)
abstract class JavaNotNullListKeyValueTakerSubclass : com.xemantic.kotlin.introspection.test.other.JavaNotNullListKeyValueTaker()

abstract class JavaNotNullListKeyValueTakerSubclassNullableListTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullListKeyValueTakerSubclassNullableListTaker()

// a join of a Java class giving the String of the key itself with the interface given nullable type arguments,
// whose one member keeps the platform String of the Java class, not null of the Kotlin member below (#468)
abstract class JavaStringOwnKeyValueTakerNullableJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringOwnKeyValueTaker<String?>(),
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTaker<String?, String?>

abstract class JavaStringOwnKeyValueTakerNullableJoinNotNullKeyNullableValueTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaStringOwnKeyValueTakerNullableJoinNotNullKeyNullableValueTaker()

// a join naming the interface before the Java class annotating its strings nullable, whose one member is the one of the interface,
// its key a platform String, not null of the Kotlin member below (#468)
abstract class JavaInterfaceFirstNullableStringKeyValueTakerJoin :
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTaker<String, String?>,
    com.xemantic.kotlin.introspection.test.other.JavaNullableStringKeyValueTaker()

abstract class JavaInterfaceFirstNullableStringKeyValueTakerJoinNotNullKeyNullableValueTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaInterfaceFirstNullableStringKeyValueTakerJoinNotNullKeyNullableValueTaker()

interface NotNullKeyValueNullableTaker {
    fun take(key: String, value: String): String?
}

// a join of the Java implementation with the interface given a nullable key, whose one member keeps the platform types
// of the Java method, of the most specific return type, the not nullable key of both Kotlin members below,
// and the nullable return type of one of them (#468)
abstract class JavaKeyValueTakerImplementationNullableKeyJoin :
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTakerImplementation<String, String>(),
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTaker<String?, String>

abstract class JavaKeyValueTakerImplementationNullableKeyJoinTwoTakersSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTakerImplementationNullableKeyJoinTwoTakers()

interface NullableKeyValueCharSequenceTaker {
    fun take(key: String?, value: String?): CharSequence
}

interface NullableKeyValueAnyTaker {
    fun take(key: String?, value: String?): Any?
}

// the Kotlin members of two Java classes below the platform join, merged level by level: the one member of the upper one,
// returning a String not nullable as the CharSequence, is more specific than the Any? of the lower one (#468)
abstract class JavaKeyValueTakerImplementationPlatformJoinNullableCharSequenceTakerAnyTakerSubclass :
    com.xemantic.kotlin.introspection.test.other.JavaKeyValueTakerImplementationPlatformJoinNullableCharSequenceTakerAnyTaker()


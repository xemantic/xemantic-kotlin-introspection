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

import com.xemantic.kotlin.introspection.othermodule.HiddenInternalHasNextIterator
import com.xemantic.kotlin.introspection.othermodule.InternalHasNextIterator
import com.xemantic.kotlin.introspection.othermodule.InternalMemberHasNextIterator
import com.xemantic.kotlin.introspection.othermodule.InternalNonOperatorNextIterator
import com.xemantic.kotlin.introspection.othermodule.NonOperatorHasNextIterator
import com.xemantic.kotlin.introspection.othermodule.PrivateHasNextIterator
import com.xemantic.kotlin.introspection.othermodule.TwoInternalHasNextIterator
import com.xemantic.kotlin.introspection.test.other.JavaGenericMethodTask
import com.xemantic.kotlin.introspection.test.other.JavaGenericNoParameterMethodTask
import com.xemantic.kotlin.introspection.test.other.JavaIntArrayTask
import com.xemantic.kotlin.introspection.test.other.JavaInfixInvokedGetterBase
import com.xemantic.kotlin.introspection.test.other.JavaInvokedGenericTask
import com.xemantic.kotlin.introspection.test.other.JavaInvokedGetterBase
import com.xemantic.kotlin.introspection.test.other.JavaInvokedInheritedTask
import com.xemantic.kotlin.introspection.test.other.JavaInvokedKotlinSubTask
import com.xemantic.kotlin.introspection.test.other.JavaInvokedTask
import com.xemantic.kotlin.introspection.test.other.JavaInvokedTaskOf
import com.xemantic.kotlin.introspection.test.other.JavaInvokedVarargTask
import com.xemantic.kotlin.introspection.test.other.JavaJoinedDefaultImplsFirstStringTask
import com.xemantic.kotlin.introspection.test.other.JavaJoinedKotlinNullableFirstStringTask
import com.xemantic.kotlin.introspection.test.other.JavaJoinedNotNullBeforeDefaultImplsStringTask
import com.xemantic.kotlin.introspection.test.other.JavaJoinedNotNullFirstStringTask
import com.xemantic.kotlin.introspection.test.other.JavaJoinedNotNullStringGetter
import com.xemantic.kotlin.introspection.test.other.JavaJoinedNullableFirstStringGetter
import com.xemantic.kotlin.introspection.test.other.JavaJoinedNullableFirstStringTask
import com.xemantic.kotlin.introspection.test.other.JavaJoinedNullableStringTask
import com.xemantic.kotlin.introspection.test.other.JavaJoinedPlatformFirstStringTask
import com.xemantic.kotlin.introspection.test.other.JavaJoinedRunTask
import com.xemantic.kotlin.introspection.test.other.JavaNoAbstractMethodTask
import com.xemantic.kotlin.introspection.test.other.JavaStringSupplier
import com.xemantic.kotlin.introspection.test.other.JavaStringTask
import com.xemantic.kotlin.introspection.test.other.JavaSyntheticShadowingBase
import com.xemantic.kotlin.introspection.test.other.JavaTwoMethodTask
import kotlin.coroutines.Continuation
import kotlin.reflect.KCallable
import kotlin.reflect.KFunction
import kotlin.reflect.KFunction1
import kotlin.reflect.KProperty
import kotlin.reflect.KSuspendFunction0
import kotlin.reflect.KSuspendFunction1

// members taking a type whose type arguments accept the ones of the parameter of the extension of the same name,
// by their variance, called instead of it, like projectedShadowing.outProjected(listOf("")):
// a projection, a covariant, or a contravariant, type argument, also nested, or of a function type,
// and the bound of a type parameter of the extension
interface ProjectedShadowedSupertype

class ProjectedComparable<T> : Comparable<List<T>> {
    override fun compareTo(other: List<T>): Int = 0
}

interface ProjectedBox<T>

class ProjectedShadowing : ProjectedShadowedSupertype {
    fun outProjected(x: Collection<out CharSequence>): Int = 0
    fun inProjected(x: MutableCollection<in String>): Int = 0
    fun starProjected(x: Comparable<*>): Int = 0
    fun anyOfStar(x: Collection<Any?>): Int = 0
    fun covariant(x: Collection<CharSequence>): Int = 0
    fun contravariant(x: Comparable<String>): Int = 0
    fun nested(x: List<Collection<CharSequence>>): Int = 0
    fun functionType(x: (String) -> CharSequence): Int = 0
    fun suspendFunctionType(x: suspend (String) -> CharSequence): Int = 0
    fun boundOfTypeParameter(x: Collection<CharSequence>): Int = 0
    fun outOfInvariant(x: ProjectedBox<out CharSequence>): Int = 0
    fun inOfInvariant(x: ProjectedBox<in String>): Int = 0
    fun nothingOfStar(x: Comparable<Nothing>): Int = 0
    fun pairOfTypeParameter(x: Pair<CharSequence, CharSequence>): Int = 0
    fun receiverFunctionType(x: String.() -> CharSequence): Int = 0
    fun listOfReceiverFunctionType(x: List<String.() -> Unit>): Int = 0
    fun listOfFunctionType(x: List<(String) -> Unit>): Int = 0
    fun collectionOfReceiverFunctionType(x: Collection<String.() -> CharSequence>): Int = 0
    fun returningReceiverFunctionType(x: () -> (String.() -> Unit)): Int = 0
    fun takingReceiverFunctionType(x: (String.() -> Unit) -> Unit): Int = 0
}

fun ProjectedShadowedSupertype.outProjected(x: List<out String>): Int = 1

fun ProjectedShadowedSupertype.inProjected(x: MutableList<in CharSequence>): Int = 1

fun ProjectedShadowedSupertype.starProjected(x: ProjectedComparable<String>): Int = 1

fun ProjectedShadowedSupertype.anyOfStar(x: List<*>): Int = 1

fun ProjectedShadowedSupertype.covariant(x: List<String>): Int = 1

fun ProjectedShadowedSupertype.contravariant(x: Comparable<CharSequence>): Int = 1

fun ProjectedShadowedSupertype.nested(x: List<List<String>>): Int = 1

fun ProjectedShadowedSupertype.functionType(x: (CharSequence) -> String): Int = 1

fun ProjectedShadowedSupertype.suspendFunctionType(x: suspend (CharSequence) -> String): Int = 1

fun <T : String> ProjectedShadowedSupertype.boundOfTypeParameter(x: List<T>): Int = 1

fun ProjectedShadowedSupertype.outOfInvariant(x: ProjectedBox<String>): Int = 1

fun ProjectedShadowedSupertype.inOfInvariant(x: ProjectedBox<Any>): Int = 1

fun ProjectedShadowedSupertype.nothingOfStar(x: Comparable<*>): Int = 1

fun <T : CharSequence> ProjectedShadowedSupertype.pairOfTypeParameter(x: Pair<T, T>): Int = 1

fun ProjectedShadowedSupertype.receiverFunctionType(x: CharSequence.() -> String): Int = 1

// a function type with a receiver as a type argument takes the lambdas of the one without it,
// like projectedShadowing.listOfReceiverFunctionType(listOf({ a -> })), unlike as the type of the parameter itself
fun ProjectedShadowedSupertype.listOfReceiverFunctionType(x: List<(String) -> Unit>): Int = 1

fun ProjectedShadowedSupertype.listOfFunctionType(x: List<String.() -> Unit>): Int = 1

fun ProjectedShadowedSupertype.collectionOfReceiverFunctionType(x: List<(CharSequence) -> String>): Int = 1

fun ProjectedShadowedSupertype.returningReceiverFunctionType(x: () -> ((String) -> Unit)): Int = 1

fun ProjectedShadowedSupertype.takingReceiverFunctionType(x: ((String) -> Unit) -> Unit): Int = 1

// and the ones whose type arguments do not accept them, so that the extension is still called,
// like projectedUnshadowing.invariant(box), of a ProjectedBox<String>, which is no ProjectedBox<CharSequence>
interface ProjectedUnshadowedSupertype

class ProjectedUnshadowing : ProjectedUnshadowedSupertype {
    fun invariant(x: ProjectedBox<CharSequence>): Int = 0
    fun nullableArgument(x: Collection<CharSequence>): Int = 0
    fun notNullOfStar(x: Collection<Any>): Int = 0
    fun inOfStar(x: MutableCollection<in String>): Int = 0
    fun inOfOut(x: ProjectedBox<in String>): Int = 0
    fun outOfStar(x: ProjectedBox<out CharSequence>): Int = 0
    fun array(x: Array<CharSequence>): Int = 0
    fun contravariantSubtype(x: Comparable<CharSequence>): Int = 0
    fun functionTypeParameter(x: (CharSequence) -> CharSequence): Int = 0
    fun notSuspendFunctionType(x: () -> CharSequence): Int = 0
    fun contravariantTypeParameter(x: Comparable<String>): Int = 0
}

fun ProjectedUnshadowedSupertype.invariant(x: ProjectedBox<String>): Int = 1

fun ProjectedUnshadowedSupertype.nullableArgument(x: List<String?>): Int = 1

fun ProjectedUnshadowedSupertype.notNullOfStar(x: List<*>): Int = 1

fun ProjectedUnshadowedSupertype.inOfStar(x: MutableList<*>): Int = 1

fun ProjectedUnshadowedSupertype.inOfOut(x: ProjectedBox<out CharSequence>): Int = 1

fun ProjectedUnshadowedSupertype.outOfStar(x: ProjectedBox<*>): Int = 1

fun ProjectedUnshadowedSupertype.array(x: Array<String>): Int = 1

fun ProjectedUnshadowedSupertype.contravariantSubtype(x: Comparable<String>): Int = 1

fun ProjectedUnshadowedSupertype.functionTypeParameter(x: (String) -> String): Int = 1

fun ProjectedUnshadowedSupertype.notSuspendFunctionType(x: suspend () -> String): Int = 1

fun <T : CharSequence> ProjectedUnshadowedSupertype.contravariantTypeParameter(x: Comparable<T>): Int = 1

// members taking a function type with a receiver, or with a context parameter, next to the extensions of the same name
// taking a function type without them, also of the same parameter types, which Kotlin calls for a lambda naming its parameters,
// like functionShapeUnshadowing.receiver { a -> "" }, which a lambda with a receiver cannot
interface FunctionShapeSupertype

class FunctionShapeUnshadowing : FunctionShapeSupertype {
    fun receiver(x: String.() -> CharSequence): Int = 0
    fun context(x: context(String) () -> CharSequence): Int = 0
    fun receiverAndParameter(x: Int.(String) -> CharSequence): Int = 0
    fun contextAndParameter(x: context(String) (Int) -> CharSequence): Int = 0
    fun sameReceiver(x: String.() -> Unit): Int = 0
}

fun FunctionShapeSupertype.receiver(x: (CharSequence) -> String): Int = 1

fun FunctionShapeSupertype.context(x: (String) -> String): Int = 1

fun FunctionShapeSupertype.receiverAndParameter(x: (Int, String) -> String): Int = 1

fun FunctionShapeSupertype.contextAndParameter(x: (String, Int) -> String): Int = 1

fun FunctionShapeSupertype.sameReceiver(x: (String) -> Unit): Int = 1

// a more specific extension taking a function type with a receiver as a type argument, called instead of the one
// taking the function type without it, like shapeSpecific.describeAll(listOf({ a -> })) of the one on ShapeSpecificReceiver
interface ShapeGeneralReceiver

class ShapeSpecificReceiver : ShapeGeneralReceiver

fun ShapeGeneralReceiver.describeAll(x: List<(String) -> Unit>): Int = 0

fun ShapeSpecificReceiver.describeAll(x: List<String.() -> Unit>): Int = 1

// member properties of a Java type with an invoke method, which Kotlin calls as an operator, invoked instead of the extension
// functions of their names, like javaInvokedShadowing.task(), also through an inherited invoke,
// unlike javaInvokedShadowing.taskOf(x = 1), which calls the extension, as Kotlin passes no named argument to a Java method
interface JavaInvokedSupertype

class JavaInvokedShadowing : JavaInvokedSupertype {
    val task: JavaInvokedTask = JavaInvokedTask()
    val inheritedTask: JavaInvokedInheritedTask = JavaInvokedInheritedTask()
    val taskOf: JavaInvokedTaskOf = JavaInvokedTaskOf()
}

fun JavaInvokedSupertype.task(): Int = 1

fun JavaInvokedSupertype.inheritedTask(): Int = 1

fun JavaInvokedSupertype.taskOf(x: Int): Int = 1

// the getters of a Java supertype, read as synthetic properties instead of the extension properties of their names,
// like syntheticShadowing.title, also when overridden in Kotlin, like syntheticShadowing.overridden,
// unlike a Kotlin function named like a getter, a static, or a protected, Java method, or a getter of another property,
// like isActive() of syntheticShadowing.active, while nullableSyntheticShadowing.nullableTitle reads the extension
interface SyntheticShadowedSupertype

open class SyntheticShadowing : JavaSyntheticShadowingBase(), SyntheticShadowedSupertype {
    override fun getOverridden(): String = ""
    fun getKotlinTitle(): String = ""
}

val SyntheticShadowedSupertype.title: String get() = "extension"

val SyntheticShadowedSupertype.isActive: Boolean get() = false

var SyntheticShadowedSupertype.name: String
    get() = "extension"
    set(value) {}

val SyntheticShadowedSupertype.overridden: String get() = "extension"

val <T : SyntheticShadowedSupertype> T.bounded: String get() = "extension"

context(text: String) val SyntheticShadowedSupertype.contextual: String get() = text

val SyntheticShadowedSupertype.active: Boolean get() = false

val SyntheticShadowedSupertype?.nullableTitle: String get() = "extension"

val SyntheticShadowedSupertype.staticTitle: String get() = "extension"

val SyntheticShadowedSupertype.protectedTitle: String get() = "extension"

val SyntheticShadowedSupertype.kotlinTitle: String get() = "extension"

// and of an object, like SyntheticShadowingObject.title, or of a companion object, like SyntheticShadowingCompanionHolder.title
object SyntheticShadowingObject : JavaSyntheticShadowingBase(), SyntheticShadowedSupertype

class SyntheticShadowingCompanionHolder {
    companion object : JavaSyntheticShadowingBase(), SyntheticShadowedSupertype
}

val SyntheticShadowingCompanionHolder.Companion.title: String get() = "extension"

val SyntheticShadowingCompanionHolder.Companion.protectedTitle: String get() = "extension"

// extensions on the supertypes of a companion object, the more specific one called on the name of the class,
// like SpecificCompanionHolder.rank of val SpecificReceiver.rank, also instead of one on a nullable receiver,
// like SpecificCompanionHolder.nullableRank of val SpecificReceiver.nullableRank, as the name of a class is never null,
// also when the class itself is of the general one, whose instance reads the other one,
// like GeneralWithSpecificCompanionHolder().rank of var GeneralReceiver.rank,
// or the other way round, like SpecificWithGeneralCompanionHolder.rank of var GeneralReceiver.rank
class SpecificCompanionHolder {
    companion object : SpecificReceiver()
}

class GeneralWithSpecificCompanionHolder : GeneralReceiver {
    companion object : SpecificReceiver()
}

class SpecificWithGeneralCompanionHolder : SpecificReceiver() {
    companion object : GeneralReceiver
}

// and of an object, like SpecificObject.nullableRank of val SpecificReceiver.nullableRank
object SpecificObject : SpecificReceiver()

// an infix extension on the supertype of a companion object, next to its member which is not infix, called only
// as InfixCompanionHolder inf 1, as InfixCompanionHolder.inf(1) calls the member, and one called both ways
interface InfixCompanionSupertype

class InfixCompanionHolder {
    companion object : InfixCompanionSupertype {
        fun inf(other: Int): Int = 0
    }
}

infix fun InfixCompanionSupertype.inf(other: Int): Int = 1

infix fun InfixCompanionSupertype.bothWays(other: Int): Int = 1

// the members which a companion object inherits, called on the name of its class too, like InheritingCompanionHolder.inherited(),
// next to the ones it declares, and next to an extension on its supertype, called for other arguments
open class InheritingCompanionBase {
    fun inherited(): Int = 0
    val inheritedProperty: Int = 0
    fun overloaded(x: Int): Int = 0
}

class InheritingCompanionHolder {
    companion object : InheritingCompanionBase() {
        fun overloaded(): Int = 0
    }
}

fun InheritingCompanionBase.overloaded(x: String): Int = 1

// members accepting Nothing, a subtype of every type, also where a contravariant type argument is expected,
// called instead of the extensions of their names, like nothingShadowing.sink(sinkOfString),
// unlike the ones taking a nullable Nothing where the type is not nullable, or an invariant one
interface NothingShadowedSupertype

interface NothingSink<in T>

class NothingShadowing : NothingShadowedSupertype {
    fun sink(x: NothingSink<Nothing>): Int = 0
    fun comparable(x: Comparable<Nothing>): Int = 0
    fun comparableOfTypeParameter(x: Comparable<Nothing>): Int = 0
    fun nested(x: Comparable<List<Nothing>>): Int = 0
    fun returningNothing(x: (String) -> Unit): Int = 0
    fun pair(x: Pair<CharSequence, Comparable<Nothing>>): Int = 0
    fun listOfNothing(x: List<String>): Int = 0
    fun nothing(x: String): Int = 0
    fun nullableNothing(x: String?): Int = 0
    fun sinkOfNullableNothing(x: NothingSink<Nothing?>): Int = 0
    fun invariantNothing(x: ProjectedBox<Nothing>): Int = 0
    fun onlyNull(x: String): Int = 0
}

fun NothingShadowedSupertype.sink(x: NothingSink<String>): Int = 1

fun NothingShadowedSupertype.comparable(x: String): Int = 1

fun <T> NothingShadowedSupertype.comparableOfTypeParameter(x: Comparable<T>): Int = 1

fun NothingShadowedSupertype.nested(x: ProjectedComparable<String>): Int = 1

fun NothingShadowedSupertype.returningNothing(x: (Any?) -> Nothing): Int = 1

fun <T : CharSequence> NothingShadowedSupertype.pair(x: Pair<T, Comparable<T>>): Int = 1

fun NothingShadowedSupertype.listOfNothing(x: List<Nothing>): Int = 1

fun NothingShadowedSupertype.nothing(x: Nothing): Int = 1

fun NothingShadowedSupertype.nullableNothing(x: Nothing?): Int = 1

fun NothingShadowedSupertype.sinkOfNullableNothing(x: NothingSink<String>): Int = 1

fun NothingShadowedSupertype.invariantNothing(x: ProjectedBox<String>): Int = 1

fun NothingShadowedSupertype.onlyNull(x: Nothing?): Int = 1

// members accepting what a star projection of a bounded type parameter is at least, called instead of the extensions,
// like boundedStarShadowing.source(sourceOfAnything), unlike the ones accepting less
interface BoundedStarShadowedSupertype

interface BoundedSource<out T : Any>

interface BoundedBox<T : CharSequence>

class BoundedStarShadowing : BoundedStarShadowedSupertype {
    fun source(x: BoundedSource<Any>): Int = 0
    fun box(x: BoundedBox<out CharSequence>): Int = 0
    fun inProjectedBox(x: BoundedBox<out CharSequence>): Int = 0
    fun narrowerSource(x: BoundedSource<CharSequence>): Int = 0
    fun narrowerBox(x: BoundedBox<out String>): Int = 0
}

fun BoundedStarShadowedSupertype.source(x: BoundedSource<*>): Int = 1

fun BoundedStarShadowedSupertype.box(x: BoundedBox<*>): Int = 1

fun BoundedStarShadowedSupertype.inProjectedBox(x: BoundedBox<in String>): Int = 1

fun BoundedStarShadowedSupertype.narrowerSource(x: BoundedSource<*>): Int = 1

fun BoundedStarShadowedSupertype.narrowerBox(x: BoundedBox<*>): Int = 1

// members taking a supertype of the function type, or of the function reference type, of the extension, called instead of it,
// like functionSupertypeShadowing.function { "" }, or functionSupertypeShadowing.reference(::describe),
// unlike one returning a narrower type, or a suspend function type, which takes no anonymous function,
// so that functionSupertypeShadowing.suspendConversion(fun(): String = "") calls the extension,
// and unlike a Function<Unit> next to a function type returning Unit, which a reference to a function returning
// anything is coerced to, so that functionSupertypeShadowing.unitFunction(::toString) calls the extension,
// also next to a function type returning Any, which a reference to a function returning a nullable value is not,
// so that functionSupertypeShadowing.anyReturning(::nullable) calls the extension, and anyBoundReturning(::nullable) too,
// unlike typeParameterReturning(::nullable), inferring R as String?
interface FunctionSupertypeShadowedSupertype

class FunctionSupertypeShadowing : FunctionSupertypeShadowedSupertype {
    fun function(x: Function<CharSequence>): Int = 0
    fun starFunction(x: Function<*>): Int = 0
    fun receiverFunction(x: Function<Unit>): Int = 0
    fun reference(x: (String) -> CharSequence): Int = 0
    fun receiverReference(x: String.() -> Unit): Int = 0
    fun callable(x: KCallable<Unit>): Int = 0
    fun narrowerFunction(x: Function<String>): Int = 0
    fun otherReference(x: (Int) -> Unit): Int = 0
    fun suspendConversion(x: suspend () -> CharSequence): Int = 0
    fun unitFunction(x: Function<Unit>): Int = 0
    fun anyFunction(x: Function<Any?>): Int = 0
    fun anyReturning(x: () -> Any): Int = 0
    fun nullableAnyReturning(x: () -> Any?): Int = 0
    fun <R> typeParameterReturning(x: () -> R): Int = 0
    fun <R : Any> anyBoundReturning(x: () -> R): Int = 0
}

fun FunctionSupertypeShadowedSupertype.function(x: () -> String): Int = 1

fun FunctionSupertypeShadowedSupertype.starFunction(x: (Int) -> String): Int = 1

fun FunctionSupertypeShadowedSupertype.receiverFunction(x: String.() -> Unit): Int = 1

fun FunctionSupertypeShadowedSupertype.reference(x: KFunction1<CharSequence, String>): Int = 1

fun FunctionSupertypeShadowedSupertype.receiverReference(x: KFunction1<String, Unit>): Int = 1

fun FunctionSupertypeShadowedSupertype.callable(x: KFunction1<String, Unit>): Int = 1

fun FunctionSupertypeShadowedSupertype.narrowerFunction(x: () -> CharSequence): Int = 1

fun FunctionSupertypeShadowedSupertype.otherReference(x: KFunction1<String, Unit>): Int = 1

fun FunctionSupertypeShadowedSupertype.suspendConversion(x: () -> String): Int = 1

fun FunctionSupertypeShadowedSupertype.unitFunction(x: () -> Unit): Int = 1

fun FunctionSupertypeShadowedSupertype.anyFunction(x: () -> Unit): Int = 1

fun FunctionSupertypeShadowedSupertype.anyReturning(x: () -> Unit): Int = 1

fun FunctionSupertypeShadowedSupertype.nullableAnyReturning(x: () -> Unit): Int = 1

fun FunctionSupertypeShadowedSupertype.typeParameterReturning(x: () -> Unit): Int = 1

fun FunctionSupertypeShadowedSupertype.anyBoundReturning(x: () -> Unit): Int = 1

// members taking a supertype of the suspend function type, or of the suspend function reference type, of the extension,
// called instead of it, see #376, like suspendFunctionSupertypeShadowing.function { "" }, or .reference(::describeSuspending),
// also a lambda of a parameter, which .parameterFunction { i -> "" } fails to infer the type of, calling the member,
// unlike a KFunction next to a suspend function type, which takes no lambda, so that .lambdaReference { "" } calls the extension,
// and unlike a Function<Unit> next to a suspend function type returning Unit, which a reference to a suspend function
// returning anything is coerced to, so that .unitFunction(::describeSuspending) calls the extension
interface SuspendFunctionSupertypeShadowedSupertype

class SuspendFunctionSupertypeShadowing : SuspendFunctionSupertypeShadowedSupertype {
    fun function(x: Function<String>): Int = 0
    fun wideFunction(x: Function<CharSequence>): Int = 0
    fun parameterFunction(x: Function<String>): Int = 0
    fun receiverFunction(x: Function<String>): Int = 0
    fun anyFunction(x: Function<Any?>): Int = 0
    fun reference(x: KFunction<String>): Int = 0
    fun parameterReference(x: KFunction<String>): Int = 0
    fun callable(x: KCallable<*>): Int = 0
    fun typedCallable(x: KCallable<String>): Int = 0
    fun referenceFunction(x: Function<String>): Int = 0
    fun unitReferenceFunction(x: Function<Unit>): Int = 0
    fun lambdaReference(x: KFunction<String>): Int = 0
    fun unitFunction(x: Function<Unit>): Int = 0
}

fun SuspendFunctionSupertypeShadowedSupertype.function(x: suspend () -> String): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.wideFunction(x: suspend () -> String): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.parameterFunction(x: suspend (Int) -> String): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.receiverFunction(x: suspend Int.() -> String): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.anyFunction(x: suspend () -> Unit): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.reference(x: KSuspendFunction0<String>): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.parameterReference(x: KSuspendFunction1<Int, String>): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.callable(x: KSuspendFunction0<String>): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.typedCallable(x: KSuspendFunction0<String>): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.referenceFunction(x: KSuspendFunction0<String>): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.unitReferenceFunction(x: KSuspendFunction0<Unit>): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.lambdaReference(x: suspend () -> String): Int = 1

fun SuspendFunctionSupertypeShadowedSupertype.unitFunction(x: suspend () -> Unit): Int = 1

// members taking a function type of another return type than Unit next to extensions taking one returning Unit, see #378,
// which a reference to a function returning anything is coerced to, also a suspend one, so that the extension is called
// unless the member takes the reference too: returning Any?, or a type parameter which every type satisfies,
// also through another one bounding it, like Q of <R, Q : R>, unlike unitCoercionShadowing.nullableUnit(::toString) of () -> Unit?,
// .unitBound(::toString) of <R : Unit?>, or .suspendAny(::nullableValue) of suspend () -> Any, of fun nullableValue(): String?,
// calling the extensions, and .boundedByInvariant(::toString, mutableListOf("")), as R is inferred as String
interface UnitCoercionShadowedSupertype

class UnitCoercionShadowing : UnitCoercionShadowedSupertype {
    fun nullableUnit(x: () -> Unit?): Int = 0
    fun parameterNullableUnit(x: (String) -> Unit?): Int = 0
    fun <R : Unit?> unitBound(x: () -> R): Int = 0
    fun <R : Unit?> nullableUnitBound(x: () -> R?): Int = 0
    fun <R, Q : R> boundedByOther(x: () -> Q): Int = 0
    fun <R, Q : R?> boundedByNullableOther(x: () -> Q): Int = 0
    fun <R : Any, Q : R?> boundedByNullableAnyBounded(x: () -> Q): Int = 0
    fun <R : Any, Q : R> boundedByAnyBounded(x: () -> Q): Int = 0
    fun <R, Q : R> boundedByWidened(x: () -> Q, y: R): Int = 0
    fun <R, Q : R> boundedByInvariant(x: () -> Q, y: MutableList<R>): Int = 0
    fun suspendAny(x: suspend () -> Any): Int = 0
    fun suspendNullableAny(x: suspend () -> Any?): Int = 0
    fun suspendNullableUnit(x: suspend () -> Unit?): Int = 0
    fun <R> suspendTypeParameter(x: suspend () -> R): Int = 0
    fun <R : Any> suspendAnyBound(x: suspend () -> R): Int = 0
    fun <R : Any> suspendNullableAnyBound(x: suspend () -> R?): Int = 0
}

fun UnitCoercionShadowedSupertype.nullableUnit(x: () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.parameterNullableUnit(x: (String) -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.unitBound(x: () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.nullableUnitBound(x: () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.boundedByOther(x: () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.boundedByNullableOther(x: () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.boundedByNullableAnyBounded(x: () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.boundedByAnyBounded(x: () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.boundedByWidened(x: () -> Unit, y: String): Int = 1

fun UnitCoercionShadowedSupertype.boundedByInvariant(x: () -> Unit, y: MutableList<String>): Int = 1

fun UnitCoercionShadowedSupertype.suspendAny(x: suspend () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.suspendNullableAny(x: suspend () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.suspendNullableUnit(x: suspend () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.suspendTypeParameter(x: suspend () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.suspendAnyBound(x: suspend () -> Unit): Int = 1

fun UnitCoercionShadowedSupertype.suspendNullableAnyBound(x: suspend () -> Unit): Int = 1

// members taking a function type without a receiver next to extensions taking one with a receiver, see #378,
// which every lambda of the latter is converted to, also by its implicit parameter, like receiverShadowing.unitReturning { },
// so that they are called instead, unless taking more parameters, which a lambda naming none is not converted to,
// so that receiverShadowing.twoParameters { } calls the extension, or no reference to a function returning a value,
// like receiverShadowing.anyReturning(String::toIntOrNull), or not every value of the receiver, like .wideParameter(fun String.() {})
interface ReceiverShadowedSupertype

class ReceiverShadowing : ReceiverShadowedSupertype {
    fun <R> typeParameterReturning(x: (String) -> R): Int = 0
    fun unitReturning(x: (String) -> Unit): Int = 0
    fun nullableAnyReturning(x: (String) -> Any?): Int = 0
    fun suspendUnitReturning(x: suspend (String) -> Unit): Int = 0
    fun twoParameters(x: (String, Int) -> Unit): Int = 0
    fun anyReturning(x: (String) -> Any): Int = 0
    fun wideParameter(x: (CharSequence) -> Unit): Int = 0
}

fun ReceiverShadowedSupertype.typeParameterReturning(x: String.() -> Unit): Int = 1

fun ReceiverShadowedSupertype.unitReturning(x: String.() -> Unit): Int = 1

fun ReceiverShadowedSupertype.nullableAnyReturning(x: String.() -> Unit): Int = 1

fun ReceiverShadowedSupertype.suspendUnitReturning(x: suspend String.() -> Unit): Int = 1

fun ReceiverShadowedSupertype.twoParameters(x: String.(Int) -> Unit): Int = 1

fun ReceiverShadowedSupertype.anyReturning(x: String.() -> Unit): Int = 1

fun ReceiverShadowedSupertype.wideParameter(x: String.() -> Unit): Int = 1

// members accepting a type parameter of the extension bounded by another one, like its bounds, called instead of the extensions,
// like boundedTypeParameterShadowing.boundedByOther(listOf("")), unlike one accepting less
interface BoundedTypeParameterShadowedSupertype

class BoundedTypeParameterShadowing : BoundedTypeParameterShadowedSupertype {
    fun boundedByOther(x: Collection<CharSequence>): Int = 0
    fun boundedByTypeOfOther(x: Collection<Collection<CharSequence>>): Int = 0
    fun pairBoundedByTypeOfOther(x: Pair<Collection<CharSequence>, Collection<CharSequence>>): Int = 0
    fun wholeBoundedByOther(x: CharSequence): Int = 0
    fun narrower(x: Collection<String>): Int = 0
}

fun <T : CharSequence, U : T> BoundedTypeParameterShadowedSupertype.boundedByOther(x: List<U>): Int = 1

fun <T : String, L : List<T>> BoundedTypeParameterShadowedSupertype.boundedByTypeOfOther(x: List<L>): Int = 1

fun <T : String, L : List<T>> BoundedTypeParameterShadowedSupertype.pairBoundedByTypeOfOther(x: Pair<L, L>): Int = 1

fun <T : CharSequence, U : T> BoundedTypeParameterShadowedSupertype.wholeBoundedByOther(x: U): Int = 1

fun <T : CharSequence, U : T> BoundedTypeParameterShadowedSupertype.narrower(x: List<U>): Int = 1

// members with a type parameter of their own, inferred from a type argument of the argument of the extension,
// or bounded by a type accepting it, called instead of the extensions, like memberTypeParameterShadowing.covariant(listOf("")),
// unlike the ones whose type parameter cannot be inferred so: of a bound which the type argument violates,
// captured from a projection nested in a type argument, inferred from two types, bounded by another type parameter,
// or having no subtype in common with the type argument, and unlike the ones bounded by a type which a lambda,
// or a function reference, is converted to, but not to the type parameter: memberTypeParameterShadowing.boundedSam { }
// and memberTypeParameterShadowing.boundedFunction(::toString) call the extensions,
// while a type parameter bounded by Any takes them like an unbounded one, like memberTypeParameterShadowing.anyBoundedSam { }
interface MemberTypeParameterShadowedSupertype

class MemberTypeParameterShadowing : MemberTypeParameterShadowedSupertype {
    fun <U> covariant(x: Collection<U>): Int = 0
    fun <U : CharSequence> boundedCovariant(x: Collection<U>): Int = 0
    fun <U : CharSequence> bounded(x: U): Int = 0
    fun <U> inProjected(x: ProjectedBox<in U>): Int = 0
    fun <U> functionParameter(x: (U) -> Unit): Int = 0
    fun <U> invariant(x: ProjectedBox<U>): Int = 0
    fun <U> captured(x: ProjectedBox<U>): Int = 0
    fun <U : CharSequence> boundedContravariant(x: Comparable<U>): Int = 0
    fun <U> nullable(x: Collection<U?>): Int = 0
    fun <U : CharSequence> boundViolated(x: Collection<U>): Int = 0
    fun <U : Any> notNullBoundViolated(x: Collection<U>): Int = 0
    fun <U> nestedCaptured(x: Collection<ProjectedBox<U>>): Int = 0
    fun <U> twice(x: (U) -> U): Int = 0
    fun <U, V : U> boundedByOther(x: Map<U, V>): Int = 0
    fun <U : CharSequence> nothingInCommon(x: ProjectedBox<in U>): Int = 0
    fun <U> receiverFunction(x: U.() -> Unit): Int = 0
    fun <U : Runnable> boundedSam(x: U): Int = 0
    fun <U : () -> Unit> boundedFunction(x: U): Int = 0
    fun <U : Any> anyBoundedSam(x: U): Int = 0
    fun <U : Any> anyBoundedFunction(x: U): Int = 0
}

fun MemberTypeParameterShadowedSupertype.covariant(x: List<String>): Int = 1

fun MemberTypeParameterShadowedSupertype.boundedCovariant(x: List<String>): Int = 1

fun MemberTypeParameterShadowedSupertype.bounded(x: String): Int = 1

fun MemberTypeParameterShadowedSupertype.inProjected(x: ProjectedBox<String>): Int = 1

fun MemberTypeParameterShadowedSupertype.functionParameter(x: (String) -> Unit): Int = 1

fun MemberTypeParameterShadowedSupertype.invariant(x: ProjectedBox<String>): Int = 1

fun MemberTypeParameterShadowedSupertype.captured(x: ProjectedBox<*>): Int = 1

fun MemberTypeParameterShadowedSupertype.boundedContravariant(x: Comparable<Any>): Int = 1

fun MemberTypeParameterShadowedSupertype.nullable(x: List<String>): Int = 1

fun MemberTypeParameterShadowedSupertype.boundViolated(x: List<Int>): Int = 1

fun MemberTypeParameterShadowedSupertype.notNullBoundViolated(x: List<String?>): Int = 1

fun MemberTypeParameterShadowedSupertype.nestedCaptured(x: List<ProjectedBox<*>>): Int = 1

fun MemberTypeParameterShadowedSupertype.twice(x: (String) -> Int): Int = 1

fun MemberTypeParameterShadowedSupertype.boundedByOther(x: HashMap<String, Int>): Int = 1

fun MemberTypeParameterShadowedSupertype.nothingInCommon(x: ProjectedBox<Int>): Int = 1

fun MemberTypeParameterShadowedSupertype.receiverFunction(x: (String) -> Unit): Int = 1

fun MemberTypeParameterShadowedSupertype.boundedSam(x: Runnable): Int = 1

fun MemberTypeParameterShadowedSupertype.boundedFunction(x: () -> Unit): Int = 1

fun MemberTypeParameterShadowedSupertype.anyBoundedSam(x: Runnable): Int = 1

fun MemberTypeParameterShadowedSupertype.anyBoundedFunction(x: (String) -> Unit): Int = 1

// members of a generic class, whose type parameter stands for the type argument of the receiver of an extension on the class,
// also for a type parameter of the extension, or for a supertype of a contravariant projection, called instead of the extensions,
// like classTypeParameterShadowing.typeParameterReceiver(listOf("")), unlike the ones which the receiver tells too little of,
// and the ones taking a type which a lambda is converted to, but not to the type parameter of the class:
// on a ClassTypeParameterShadowing<in (String) -> Unit>, .inProjectedFunction { it.length } calls the extension,
// and so does .typeParameter { s -> } on a ClassTypeParameterShadowing<String.() -> Unit>
class ClassTypeParameterShadowing<T> {
    fun inProjectedReceiver(x: Collection<T>): Int = 0
    fun typeParameterReceiver(x: Collection<T>): Int = 0
    fun boundedTypeParameterReceiver(x: Collection<T>): Int = 0
    fun boundedByTypeParameterReceiver(x: Collection<T>): Int = 0
    fun contravariant(x: Comparable<T>): Int = 0
    fun contravariantAny(x: Comparable<T>): Int = 0
    fun invariant(x: ProjectedBox<T>): Int = 0
    fun nested(x: T): Int = 0
    fun outProjectedReceiver(x: Collection<T>): Int = 0
    fun contravariantInProjectedReceiver(x: Comparable<T>): Int = 0
    fun nullableTypeParameter(x: T): Int = 0
    fun starProjectedReceiver(x: Collection<T>): Int = 0
    fun inProjectedFunction(x: T): Int = 0
    fun typeParameter(x: T): Int = 0
    fun boundedTypeParameter(x: T): Int = 0
}

fun ClassTypeParameterShadowing<in String>.inProjectedReceiver(x: List<String>): Int = 1

fun <T> ClassTypeParameterShadowing<T>.typeParameterReceiver(x: List<T>): Int = 1

fun <T : CharSequence> ClassTypeParameterShadowing<T>.boundedTypeParameterReceiver(x: List<T>): Int = 1

fun <T, U : T> ClassTypeParameterShadowing<T>.boundedByTypeParameterReceiver(x: List<U>): Int = 1

fun <T> ClassTypeParameterShadowing<T>.contravariant(x: Comparable<T>): Int = 1

fun <T> ClassTypeParameterShadowing<T>.contravariantAny(x: Comparable<Any?>): Int = 1

fun <T> ClassTypeParameterShadowing<T>.invariant(x: ProjectedBox<T>): Int = 1

fun <T> ClassTypeParameterShadowing<List<T>>.nested(x: List<T>): Int = 1

fun <T> ClassTypeParameterShadowing<out T>.outProjectedReceiver(x: List<T>): Int = 1

fun ClassTypeParameterShadowing<in String>.contravariantInProjectedReceiver(x: Comparable<CharSequence>): Int = 1

fun <T> ClassTypeParameterShadowing<T>.nullableTypeParameter(x: T?): Int = 1

fun ClassTypeParameterShadowing<*>.starProjectedReceiver(x: List<String>): Int = 1

fun ClassTypeParameterShadowing<in (String) -> Unit>.inProjectedFunction(x: (String) -> Unit): Int = 1

fun <T> ClassTypeParameterShadowing<T>.typeParameter(x: T): Int = 1

fun <T : CharSequence> ClassTypeParameterShadowing<T>.boundedTypeParameter(x: T): Int = 1

// and of a class with two type parameters, each standing for its own type argument of the receiver
class TwoClassTypeParametersShadowing<T, U> {
    fun map(x: Map<T, U>): Int = 0
    fun sameTypeParameter(x: Map<T, U>): Int = 0
    fun swapped(x: Map<T, U>): Int = 0
}

fun <A, B> TwoClassTypeParametersShadowing<A, B>.map(x: Map<A, B>): Int = 1

fun <A> TwoClassTypeParametersShadowing<A, A>.sameTypeParameter(x: HashMap<A, A>): Int = 1

fun <A, B> TwoClassTypeParametersShadowing<B, A>.swapped(x: Map<A, B>): Int = 1

// members of a final class called instead of the extensions on a type parameter bounded by the class, which stands for it,
// like pinnedReceiverShadowing.pinned { }, unlike one bounded by the nullable class, inferred also as the nullable one
class PinnedReceiverShadowing {
    fun pinned(x: PinnedReceiverShadowing.() -> Unit): Int = 0
    fun box(x: ProjectedBox<PinnedReceiverShadowing>): Int = 0
    fun nullableBound(x: ProjectedBox<PinnedReceiverShadowing>): Int = 0
}

fun <T : PinnedReceiverShadowing> T.pinned(x: T.() -> Unit): Int = 1

fun <T : PinnedReceiverShadowing> T.box(x: ProjectedBox<T>): Int = 1

fun <T : PinnedReceiverShadowing?> T.nullableBound(x: ProjectedBox<T>): Int = 1

// and one of an open class, whose subclass the type parameter is inferred as, like openReceiverSubclass.openBox(boxOfSubclass)
open class OpenReceiverUnshadowing {
    fun openBox(x: ProjectedBox<OpenReceiverUnshadowing>): Int = 0
}

fun <T : OpenReceiverUnshadowing> T.openBox(x: ProjectedBox<T>): Int = 1

// members of a class with a covariant type parameter in a contravariant position, accepting the argument of the extension
// for any receiver, like covariantShadowing.contravariant(comparableToCharSequence), also on a CovariantShadowing<Nothing>,
// unlike in a covariant position, where covariantShadowingOfNothing.covariant(listOf("")) calls the extension
class CovariantShadowing<out T> {
    fun contravariant(x: Comparable<@UnsafeVariance T>): Int = 0
    fun functionParameter(x: (T) -> Unit): Int = 0
    fun covariant(x: Collection<@UnsafeVariance T>): Int = 0
}

fun CovariantShadowing<String>.contravariant(x: Comparable<CharSequence>): Int = 1

fun CovariantShadowing<CharSequence>.functionParameter(x: (Any) -> Unit): Int = 1

fun CovariantShadowing<String>.covariant(x: List<String>): Int = 1

// and one of a class with a contravariant type parameter in a contravariant position, where
// contravariantUnshadowingOfAny.contravariant(comparableToString) calls the extension
class ContravariantUnshadowing<in T> {
    fun contravariant(x: Comparable<@UnsafeVariance T>): Int = 0
    fun covariant(x: T): Int = 0
}

fun ContravariantUnshadowing<String>.contravariant(x: Comparable<String>): Int = 1

fun ContravariantUnshadowing<String>.covariant(x: String): Int = 1

// members of a class with a contravariant type parameter, called instead of the extensions for any supertype of the type argument
// of the receiver, like contravariantShadowingOfAny.nullable(null), contravariantShadowingOfAny.sam { },
// as a member taking Any takes a lambda too, or contravariantShadowingOfAny.nestedSink(sinkOfSinkOfString),
// unlike next to a functional interface with a supertype, like contravariantShadowingOfMarker.markedSam { },
// or a function type, like contravariantShadowingOfFunctionOfUnit.function(::returnsString),
// or a generic functional interface taking its type parameter, like contravariantShadowingOfStarGenericSam.genericSam { s: String -> }
interface ContravariantShadowingMarker

fun interface ContravariantShadowingSam {
    fun run()
}

fun interface ContravariantShadowingMarkedSam : ContravariantShadowingMarker {
    fun run()
}

fun interface ContravariantShadowingGenericSam<T> {
    fun run(t: T)
}

class ContravariantShadowing<in T> {
    fun nullable(x: T): Int = 0
    fun sam(x: T): Int = 0
    fun runnable(x: T): Int = 0
    fun nestedSink(x: NothingSink<NothingSink<T>>): Int = 0
    fun markedSam(x: T): Int = 0
    fun function(x: T): Int = 0
    fun genericSam(x: T): Int = 0
}

fun ContravariantShadowing<String?>.nullable(x: String?): Int = 1

fun ContravariantShadowing<ContravariantShadowingSam>.sam(x: ContravariantShadowingSam): Int = 1

fun ContravariantShadowing<in Runnable>.runnable(x: Runnable): Int = 1

fun ContravariantShadowing<String>.nestedSink(x: NothingSink<NothingSink<String>>): Int = 1

fun ContravariantShadowing<ContravariantShadowingMarkedSam>.markedSam(x: ContravariantShadowingMarkedSam): Int = 1

fun ContravariantShadowing<() -> Unit>.function(x: () -> Unit): Int = 1

fun ContravariantShadowing<ContravariantShadowingGenericSam<String>>.genericSam(x: ContravariantShadowingGenericSam<String>): Int = 1

// a member taking an inner class of a generic outer class, called instead of the extension only when its outer type
// accepts the one of the extension, like innerShadowing.sameOuter(inner), unlike innerShadowing.otherOuter(inner)
class ShadowingOuter<T> {
    inner class Inner
}

interface InnerShadowedSupertype

class InnerShadowing : InnerShadowedSupertype {
    fun sameOuter(x: ShadowingOuter<String>.Inner): Int = 0
    fun projectedOuter(x: ShadowingOuter<out CharSequence>.Inner): Int = 0
    fun otherOuter(x: ShadowingOuter<CharSequence>.Inner): Int = 0
    fun listOfOtherOuter(x: List<ShadowingOuter<CharSequence>.Inner>): Int = 0
}

fun InnerShadowedSupertype.sameOuter(x: ShadowingOuter<String>.Inner): Int = 1

fun InnerShadowedSupertype.projectedOuter(x: ShadowingOuter<String>.Inner): Int = 1

fun InnerShadowedSupertype.otherOuter(x: ShadowingOuter<String>.Inner): Int = 1

fun InnerShadowedSupertype.listOfOtherOuter(x: List<ShadowingOuter<String>.Inner>): Int = 1

// a more specific extension taking an inner class of another outer type, which does not shadow the general one
interface InnerGeneralReceiver

class InnerSpecificReceiver : InnerGeneralReceiver

fun InnerGeneralReceiver.inner(x: ShadowingOuter<String>.Inner): Int = 0

fun InnerSpecificReceiver.inner(x: ShadowingOuter<CharSequence>.Inner): Int = 1

// member properties of the Java types whose invoke Kotlin calls instead of the extension functions of their names:
// taking only a vararg, like javaInvokeShapesShadowing.varargTask(), of a generic type, like genericTask(),
// of a Java getter read as a synthetic property, like got(), or run(), of a function type,
// or inherited from a Kotlin class, taking the named arguments, like kotlinSubTask(x = 1),
// and of a generic Kotlin type, whose type argument its invoke takes, like genericKotlinTask(1),
// unlike gotOf(x = 1), as Kotlin passes no named argument to a Java method
open class KotlinInvokedOpenTask {
    operator fun invoke(x: Int): Int = 0
}

class KotlinInvokedGenericTask<T> {
    operator fun invoke(x: T): Int = 0
}

interface JavaInvokeShapesShadowedSupertype

class JavaInvokeShapesShadowing : JavaInvokedGetterBase(), JavaInvokeShapesShadowedSupertype {
    val varargTask: JavaInvokedVarargTask = JavaInvokedVarargTask()
    val genericTask: JavaInvokedGenericTask<String> = JavaInvokedGenericTask()
    val kotlinSubTask: JavaInvokedKotlinSubTask = JavaInvokedKotlinSubTask()
    val genericKotlinTask: KotlinInvokedGenericTask<Int> = KotlinInvokedGenericTask()
    val otherGenericKotlinTask: KotlinInvokedGenericTask<String> = KotlinInvokedGenericTask()
}

fun JavaInvokeShapesShadowedSupertype.varargTask(): Int = 1

fun JavaInvokeShapesShadowedSupertype.genericTask(): Int = 1

fun JavaInvokeShapesShadowedSupertype.got(): Int = 1

fun JavaInvokeShapesShadowedSupertype.run(): Int = 1

fun JavaInvokeShapesShadowedSupertype.kotlinSubTask(x: Int): Int = 1

fun JavaInvokeShapesShadowedSupertype.genericKotlinTask(x: Int): Int = 1

fun JavaInvokeShapesShadowedSupertype.otherGenericKotlinTask(x: Int): Int = 1

fun JavaInvokeShapesShadowedSupertype.gotOf(x: Int): Int = 1

// members taking more parameters than the extension of their name, all of them optional, called instead of it,
// like optionalParametersShadowing.defaulted(), or optionalParametersShadowing.trailingDefault(x = 1),
// unlike one with a required parameter, a vararg which takes no named argument, like variadicNamed(x = 1),
// and one whose last parameter takes the trailing lambda instead, like trailingLambda { }
interface OptionalParametersShadowedSupertype

class OptionalParametersShadowing : OptionalParametersShadowedSupertype {
    fun defaulted(x: Int = 0): Int = 0
    fun variadic(vararg x: Int): Int = 0
    fun trailingDefault(x: Int, more: Int = 0): Int = 0
    fun required(x: Int, more: Int = 0): Int = 0
    fun variadicNamed(vararg x: Int): Int = 0
    fun trailingLambda(x: () -> Unit, more: Int = 0): Int = 0
    fun trailingAny(x: Any, more: Int = 0): Int = 0
}

fun OptionalParametersShadowedSupertype.defaulted(): Int = 1

fun OptionalParametersShadowedSupertype.variadic(): Int = 1

fun OptionalParametersShadowedSupertype.trailingDefault(x: Int): Int = 1

fun OptionalParametersShadowedSupertype.required(): Int = 1

fun OptionalParametersShadowedSupertype.variadicNamed(x: Int): Int = 1

fun OptionalParametersShadowedSupertype.trailingLambda(x: () -> Unit): Int = 1

fun OptionalParametersShadowedSupertype.trailingAny(x: Any): Int = 1

// extensions on a nullable supertype, never called next to the more specific ones on a nullable receiver,
// like nullableSpecificShadowing.bothNullable, also on a nullable value, unlike next to the ones which are not nullable,
// like nullableValue.onlyGeneralNullable, also of an object, whose value can be null too
open class NullableGeneralReceiver

open class NullableSpecificReceiver : NullableGeneralReceiver()

class NullableSpecificShadowing : NullableSpecificReceiver()

object NullableSpecificObject : NullableSpecificReceiver() {
    val member: Int = 0
}

class NullableSpecificCompanionHolder {
    companion object : NullableSpecificReceiver()
}

val NullableSpecificReceiver?.bothNullable: Int get() = 1

val NullableGeneralReceiver?.bothNullable: Int get() = 0

val NullableSpecificReceiver?.boundedNullable: Int get() = 1

val <T : NullableGeneralReceiver?> T.boundedNullable: Int get() = 0

val NullableSpecificReceiver.onlyGeneralNullable: Int get() = 1

val NullableGeneralReceiver?.onlyGeneralNullable: Int get() = 0

val NullableSpecificReceiver.same: Int get() = 1

val NullableSpecificReceiver?.same: Int @JvmName("getNullableSame") get() = 0

val NullableSpecificReceiver.boundedGeneralNullable: Int get() = 1

val <T : NullableGeneralReceiver?> T.boundedGeneralNullable: Int get() = 0

val NullableGeneralReceiver?.member: Int get() = 1

fun NullableSpecificReceiver?.describeNullable(x: Int): Int = 1

fun NullableGeneralReceiver?.describeNullable(x: Int): Int = 0

// extensions on type parameters, never called next to the more specific ones of the same package, see #382,
// like genericSpecific.boundedBySubclass() of fun <T : GenericSpecificReceiver> T.boundedBySubclass(),
// see TestUnboundedReceiverExtensions for the ones on an unbounded type parameter,
// also instead of one on a supertype, like genericSpecific.onSupertype(),
// while one on a class is called instead of one on a type parameter, when neither of them is more specific,
// like genericSpecific.nextToNullable() of fun GenericSpecificReceiver?.nextToNullable(),
// or genericSpecific.nextToInterface() of fun GenericOtherReceiver.nextToInterface(),
// and a nullable value calls the only one taking it, like nullableGenericSpecific.nullableBoundedBySubclass()
interface GenericOtherReceiver

open class GenericGeneralReceiver

open class GenericSpecificReceiver : GenericGeneralReceiver(), GenericOtherReceiver

fun <T : GenericGeneralReceiver> T.boundedBySubclass(): Int = 0

fun <T : GenericSpecificReceiver> T.boundedBySubclass(): Int = 1

fun <T : GenericGeneralReceiver?> T.nullableBoundedBySubclass(): Int = 0

fun <T : GenericSpecificReceiver> T.nullableBoundedBySubclass(): Int = 1

fun GenericGeneralReceiver.onSupertype(): Int = 0

fun <T : GenericSpecificReceiver> T.onSupertype(): Int = 1

fun <T : GenericGeneralReceiver> T.nextToNullable(): Int = 0

fun GenericSpecificReceiver?.nextToNullable(): Int = 1

fun <T : GenericGeneralReceiver> T.nextToInterface(): Int = 0

fun GenericOtherReceiver.nextToInterface(): Int = 1

val <T : GenericGeneralReceiver> T.genericRank: Int get() = 0

val <T : GenericSpecificReceiver> T.genericRank: Int get() = 1

// infix extensions on the supertype of a companion object, called only as InfixMembersCompanionHolder invoked 1,
// or optional 1, next to its members called for InfixMembersCompanionHolder.invoked(1), or optional(other = 1):
// a property of a type with an operator invoke, and a function taking one more parameter, which is optional,
// unlike the ones next to a vararg, or a function type, called also as InfixMembersCompanionHolder.variadic(other = 1)
class InfixInvokedTask {
    operator fun invoke(other: Int): Int = 0
}

class InfixMembersCompanionHolder {
    companion object : InfixCompanionSupertype {
        val invoked: InfixInvokedTask = InfixInvokedTask()
        fun optional(other: Int, more: Int = 0): Int = 0
        fun variadic(vararg other: Int): Int = 0
        val functionTyped: (Int) -> Int = { it }
    }
}

infix fun InfixCompanionSupertype.invoked(other: Int): Int = 1

infix fun InfixCompanionSupertype.optional(other: Int): Int = 1

infix fun InfixCompanionSupertype.variadic(other: Int): Int = 1

infix fun InfixCompanionSupertype.functionTyped(other: Int): Int = 1

// and the ones next to a property of a type with an infix operator invoke, invoked also by InfixOperatorInvokedCompanionHolder infixInvoked 1,
// so that no call reaches the infix extension, and only InfixOperatorInvokedCompanionHolder + 1 the infix operator one, see #378,
// also on an instance, like infixOperatorInvokedPropertyHolder infixInvoked 1
class InfixOperatorInvokedTask {
    infix operator fun invoke(other: Int): Int = 0
}

class InfixOperatorInvokedCompanionHolder {
    companion object : InfixCompanionSupertype, InfixOperatorCompanionSupertype {
        val infixInvoked: InfixOperatorInvokedTask = InfixOperatorInvokedTask()
        val plus: InfixOperatorInvokedTask = InfixOperatorInvokedTask()
    }
}

class InfixOperatorInvokedPropertyHolder : InfixCompanionSupertype {
    val infixInvoked: InfixOperatorInvokedTask = InfixOperatorInvokedTask()
}

infix fun InfixCompanionSupertype.infixInvoked(other: Int): Int = 1

// and the ones next to the getters of a Java supertype of the companion object, read as synthetic properties of a type
// with an operator invoke, called only as JavaInfixInvokedGetterHolder gotInfix 1, or JavaInfixInvokedGetterHolder + 1,
// as JavaInfixInvokedGetterHolder.gotInfix(1), and JavaInfixInvokedGetterHolder.plus(1), invoke the properties
class JavaInfixInvokedGetterHolder {
    companion object : JavaInfixInvokedGetterBase(), InfixCompanionSupertype, OperatorCompanionSupertype
}

infix fun InfixCompanionSupertype.gotInfix(other: Int): Int = 1

// operator extensions on the supertype of a companion object, called only as OperatorCompanionHolder + 1,
// OperatorCompanionHolder[1], 1 in OperatorCompanionHolder, -OperatorCompanionHolder, or OperatorCompanionHolder(1),
// next to its members which are no operators, called for OperatorCompanionHolder.plus(1),
// and one called both ways, like OperatorCompanionHolder - 1, or OperatorCompanionHolder.minus(1)
interface OperatorCompanionSupertype

class OperatorCompanionHolder {
    companion object : OperatorCompanionSupertype {
        fun plus(other: Int): Int = 0
        fun get(index: Int): Int = 0
        fun contains(other: Int): Boolean = false
        fun unaryMinus(): Int = 0
        fun invoke(other: Int): Int = 0
        fun rangeTo(other: Int): Int = 0
        fun inc(): OperatorCompanionSupertype = this
    }
}

// and one whose invoke the constructor is called instead of, like OperatorConstructedCompanionHolder(1),
// but not for OperatorConstructedCompanionHolder(other = 1), naming no parameter of the constructor
class OperatorConstructedCompanionHolder(val value: Int) {
    companion object : OperatorCompanionSupertype {
        fun invoke(other: Int): Int = 0
    }
}

// and one whose invoke the constructor is always called instead of, also for OperatorSameNameConstructedCompanionHolder(other = 1)
class OperatorSameNameConstructedCompanionHolder(val other: Int) {
    companion object : OperatorCompanionSupertype {
        fun invoke(other: Int): Int = 0
    }
}

// and ones whose constructor is called for OperatorVarargConstructedCompanionHolder(1), taking it as a vararg,
// or for OperatorLongConstructedCompanionHolder(1), taking the integer literal as a Long, see #417,
// while OperatorLongConstructedCompanionHolder(other = 1), and the .Companion(1) of both, call the extension
class OperatorVarargConstructedCompanionHolder(vararg val values: Int) {
    companion object : OperatorCompanionSupertype {
        fun invoke(other: Int): Int = 0
    }
}

class OperatorLongConstructedCompanionHolder(val value: Long) {
    companion object : OperatorCompanionSupertype {
        fun invoke(other: Int): Int = 0
    }
}

// and ones whose constructor OperatorPrivatelyConstructedCompanionHolder(1), OperatorHiddenConstructedCompanionHolder(1),
// or OperatorOtherwiseConstructedCompanionHolder(1),
// cannot call, so they call the extension
class OperatorPrivatelyConstructedCompanionHolder private constructor(val other: Int) {
    companion object : OperatorCompanionSupertype {
        fun invoke(other: Int): Int = 0
    }
}

class OperatorHiddenConstructedCompanionHolder @Deprecated("Use invoke", level = DeprecationLevel.HIDDEN) constructor(val other: Int) {
    companion object : OperatorCompanionSupertype {
        fun invoke(other: Int): Int = 0
    }
}

class OperatorOtherwiseConstructedCompanionHolder(val other: String) {
    companion object : OperatorCompanionSupertype {
        fun invoke(other: Int): Int = 0
    }
}

// and ones whose constructor takes a functional interface, a Java one, or a fun interface, see #378,
// which a lambda, a function reference, and a value of a function type are converted to,
// so that it is always called instead of an invoke taking the function type of its abstract method,
// like SamConstructedCompanionHolder { }, or KotlinSamConstructedCompanionHolder(task = task),
// unlike one taking the function type of another return type, like SamOtherwiseConstructedCompanionHolder(task) of task: () -> String,
// or an interface which is no fun interface, like PlainInterfaceConstructedCompanionHolder { }, calling the extensions
interface LambdaOperatorCompanionSupertype

operator fun LambdaOperatorCompanionSupertype.invoke(task: () -> Unit): Int = 1

interface StringLambdaOperatorCompanionSupertype

operator fun StringLambdaOperatorCompanionSupertype.invoke(task: () -> String): Int = 1

fun interface ConstructedTask {
    fun run()
}

interface PlainConstructedTask {
    fun run()
}

class SamConstructedCompanionHolder(val task: Runnable) {
    companion object : LambdaOperatorCompanionSupertype {
        fun invoke(task: () -> Unit): Int = 0
    }
}

class KotlinSamConstructedCompanionHolder(val task: ConstructedTask) {
    companion object : LambdaOperatorCompanionSupertype {
        fun invoke(task: () -> Unit): Int = 0
    }
}

class SamOtherwiseConstructedCompanionHolder(val task: Runnable) {
    companion object : StringLambdaOperatorCompanionSupertype {
        fun invoke(task: () -> String): Int = 0
    }
}

// and one taking a Java interface whose abstract method is generic, to which no lambda is converted,
// like GenericMethodConstructedCompanionHolder { }, calling the extension
interface IntLambdaOperatorCompanionSupertype

operator fun IntLambdaOperatorCompanionSupertype.invoke(task: (Int) -> Unit): Int = 1

class GenericMethodConstructedCompanionHolder(val task: JavaGenericMethodTask) {
    companion object : IntLambdaOperatorCompanionSupertype {
        fun invoke(task: (Int) -> Unit): Int = 0
    }
}

class PlainInterfaceConstructedCompanionHolder(val task: PlainConstructedTask) {
    companion object : LambdaOperatorCompanionSupertype {
        fun invoke(task: () -> Unit): Int = 0
    }
}

// and ones whose constructor takes a functional interface of other types, see #409:
// a Java one taking a platform type, String!, to which a (String) -> Unit is converted, or an int[],
// one returning a platform type, to which a () -> String? is converted,
// one inheriting the same run() from two interfaces, and a generic fun interface, of the type argument substituted,
// while GenericNullableConstructedCompanionHolder(task) of task: (String) -> Unit calls the extension, taking no String?,
// and so does GenericNoParameterMethodConstructedCompanionHolder { }, as no lambda is converted to a generic method
interface StringTakingLambdaOperatorCompanionSupertype

operator fun StringTakingLambdaOperatorCompanionSupertype.invoke(task: (String) -> Unit): Int = 1

interface IntArrayTakingLambdaOperatorCompanionSupertype

operator fun IntArrayTakingLambdaOperatorCompanionSupertype.invoke(task: (IntArray) -> Unit): Int = 1

interface NullableStringLambdaOperatorCompanionSupertype

operator fun NullableStringLambdaOperatorCompanionSupertype.invoke(task: () -> String?): Int = 1

fun interface GenericConstructedTask<T> {
    fun run(t: T)
}

class JavaStringTaskConstructedCompanionHolder(val task: JavaStringTask) {
    companion object : StringTakingLambdaOperatorCompanionSupertype {
        fun invoke(task: (String) -> Unit): Int = 0
    }
}

class JavaIntArrayTaskConstructedCompanionHolder(val task: JavaIntArrayTask) {
    companion object : IntArrayTakingLambdaOperatorCompanionSupertype {
        fun invoke(task: (IntArray) -> Unit): Int = 0
    }
}

class JavaStringSupplierConstructedCompanionHolder(val task: JavaStringSupplier) {
    companion object : NullableStringLambdaOperatorCompanionSupertype {
        fun invoke(task: () -> String?): Int = 0
    }
}

class JavaJoinedRunTaskConstructedCompanionHolder(val task: JavaJoinedRunTask) {
    companion object : LambdaOperatorCompanionSupertype {
        fun invoke(task: () -> Unit): Int = 0
    }
}

class GenericConstructedCompanionHolder(val task: GenericConstructedTask<String>) {
    companion object : StringTakingLambdaOperatorCompanionSupertype {
        fun invoke(task: (String) -> Unit): Int = 0
    }
}

class GenericNullableConstructedCompanionHolder(val task: GenericConstructedTask<String?>) {
    companion object : StringTakingLambdaOperatorCompanionSupertype {
        fun invoke(task: (String) -> Unit): Int = 0
    }
}

class GenericNoParameterMethodConstructedCompanionHolder(val task: JavaGenericNoParameterMethodTask) {
    companion object : LambdaOperatorCompanionSupertype {
        fun invoke(task: () -> Unit): Int = 0
    }
}

// members taking a type parameter bounded by a Java interface which is no functional interface, see #409:
// of a generic method, also without parameters, of no abstract method, or of two abstract methods, to which no lambda is converted,
// so that genericMethodSamShadowing.run { } calls neither, and every argument of the extension is taken by the member
interface GenericMethodSamShadowedSupertype

class GenericMethodSamShadowing : GenericMethodSamShadowedSupertype {
    fun <U : JavaGenericMethodTask> run(x: U): Int = 0
    fun <U : JavaGenericNoParameterMethodTask> runWithoutParameters(x: U): Int = 0
    fun <U : JavaNoAbstractMethodTask> runNone(x: U): Int = 0
    fun <U : JavaTwoMethodTask> runEither(x: U): Int = 0
}

fun GenericMethodSamShadowedSupertype.run(x: JavaGenericMethodTask): Int = 1

fun GenericMethodSamShadowedSupertype.runWithoutParameters(x: JavaGenericNoParameterMethodTask): Int = 1

fun GenericMethodSamShadowedSupertype.runNone(x: JavaNoAbstractMethodTask): Int = 1

fun GenericMethodSamShadowedSupertype.runEither(x: JavaTwoMethodTask): Int = 1

// members taking a functional interface, which Kotlin converts every value of the function type of the extension to, see #409,
// like samMemberShadowing.run(task) of task: () -> Unit, also a lambda, or a reference,
// unlike the function type of another return type, like samMemberShadowing.supply(task) of task: () -> String,
// or of the nullability the other one of the joined methods of a functional interface tells, see #409,
// like samMemberShadowing.getJoined(task) of task: () -> String?, or .acceptJoined(task) of task: (String) -> Unit
interface SamMemberShadowedSupertype

class SamMemberShadowing : SamMemberShadowedSupertype {
    fun run(x: Runnable): Int = 0
    fun accept(x: JavaStringTask): Int = 0
    fun take(x: GenericConstructedTask<String>): Int = 0
    fun supply(x: Runnable): Int = 0
    fun getJoined(x: JavaJoinedNotNullStringGetter): Int = 0
    fun acceptJoined(x: JavaJoinedNullableStringTask): Int = 0
    fun acceptNotNullFirst(x: JavaJoinedNotNullFirstStringTask): Int = 0
    fun acceptNullableFirst(x: JavaJoinedNullableFirstStringTask): Int = 0
    fun getNullableFirst(x: JavaJoinedNullableFirstStringGetter): Int = 0
    fun acceptPlatformFirst(x: JavaJoinedPlatformFirstStringTask): Int = 0
    fun acceptKotlinNullableFirst(x: JavaJoinedKotlinNullableFirstStringTask): Int = 0
    fun acceptDefaultImplsFirst(x: JavaJoinedDefaultImplsFirstStringTask): Int = 0
    fun acceptNotNullBeforeDefaultImpls(x: JavaJoinedNotNullBeforeDefaultImplsStringTask): Int = 0
}

fun SamMemberShadowedSupertype.run(x: () -> Unit): Int = 1

fun SamMemberShadowedSupertype.accept(x: (String?) -> Unit): Int = 1

fun SamMemberShadowedSupertype.take(x: (String) -> Unit): Int = 1

fun SamMemberShadowedSupertype.supply(x: () -> String): Int = 1

fun SamMemberShadowedSupertype.getJoined(x: () -> String?): Int = 1

fun SamMemberShadowedSupertype.acceptJoined(x: (String) -> Unit): Int = 1

// next to members taking Java functional interfaces joining methods which disagree on nullability, see #460:
// samMemberShadowing.acceptNotNullFirst(task) of task: (String?) -> Unit calls the member, its run typed as (String) -> Unit,
// while samMemberShadowing.acceptNullableFirst(task) of task: (String) -> Unit calls the extension, its run typed as (String?) -> Unit,
// and samMemberShadowing.getNullableFirst(task) of task: () -> String calls the member
fun SamMemberShadowedSupertype.acceptNotNullFirst(x: (String?) -> Unit): Int = 1

fun SamMemberShadowedSupertype.acceptNullableFirst(x: (String) -> Unit): Int = 1

fun SamMemberShadowedSupertype.getNullableFirst(x: () -> String): Int = 1

// samMemberShadowing.acceptPlatformFirst(task) of task: (String?) -> Unit calls the member,
// its run typed by the superinterface telling the nullability, as the one named first tells nothing,
// and so does samMemberShadowing.acceptKotlinNullableFirst(task), its run typed by the Kotlin interface named first, see #460
fun SamMemberShadowedSupertype.acceptPlatformFirst(x: (String?) -> Unit): Int = 1

fun SamMemberShadowedSupertype.acceptKotlinNullableFirst(x: (String?) -> Unit): Int = 1

// an interface whose abstract member a Java interface joins, see JavaJoinedKotlinNullableFirstStringTask
interface KotlinNullableStringTask {
    fun run(s: String?)
}

// next to members taking Java interfaces joining a member with a body of an interface compiled with -jvm-default=disable,
// which K2 takes for no functional interfaces, samMemberShadowing.acceptDefaultImplsFirst(task) of task: (String?) -> Unit,
// and samMemberShadowing.acceptNotNullBeforeDefaultImpls(task) of task: (String) -> Unit call the extensions, see #460
fun SamMemberShadowedSupertype.acceptDefaultImplsFirst(x: (String?) -> Unit): Int = 1

fun SamMemberShadowedSupertype.acceptNotNullBeforeDefaultImpls(x: (String) -> Unit): Int = 1

// members taking suspend function types nested in a type argument, or given a reference to a suspend function, see #409,
// like suspendTypeArgumentShadowing.all(tasks) of tasks: List<suspend () -> Unit>, or .run(::suspending), or .run(reference)
// of reference: KSuspendFunction0<Unit>
interface SuspendTypeArgumentShadowedSupertype

class SuspendTypeArgumentShadowing : SuspendTypeArgumentShadowedSupertype {
    fun all(x: Collection<suspend () -> Unit>): Int = 0
    fun <U : suspend () -> Unit> each(x: Collection<U>): Int = 0
    fun run(x: suspend () -> Unit): Int = 0
}

fun SuspendTypeArgumentShadowedSupertype.all(x: List<suspend () -> Unit>): Int = 1

fun SuspendTypeArgumentShadowedSupertype.each(x: List<suspend () -> Unit>): Int = 1

fun SuspendTypeArgumentShadowedSupertype.run(x: KSuspendFunction0<Unit>): Int = 1

// a member taking the type which the metadata stores a suspend function type as, see #443,
// next to an extension taking the suspend function type, which continuationShadowing.run(task) of task: suspend () -> Unit calls
interface ContinuationShadowedSupertype

class ContinuationShadowing : ContinuationShadowedSupertype {
    fun run(x: (Continuation<Unit>) -> Any?): Int = 0
}

fun ContinuationShadowedSupertype.run(x: suspend () -> Unit): Int = 1

operator fun OperatorCompanionSupertype.plus(other: Int): Int = 1

operator fun OperatorCompanionSupertype.minus(other: Int): Int = 1

operator fun OperatorCompanionSupertype.get(index: Int): Int = 1

operator fun OperatorCompanionSupertype.contains(other: Int): Boolean = true

operator fun OperatorCompanionSupertype.unaryMinus(): Int = 1

operator fun OperatorCompanionSupertype.invoke(other: Int): Int = 1

operator fun OperatorCompanionSupertype.rangeTo(other: Int): Int = 1

operator fun OperatorCompanionSupertype.inc(): OperatorCompanionSupertype = this

// operator extensions on the supertype of a companion object called by statements, see #417,
// like for (x in StatementOperatorCompanionHolder) { }, val (a) = StatementOperatorCompanionHolder,
// or val (_, b) = StatementOperatorCompanionHolder, which takes the operator component1 extension too,
// next to its members which are no operators, called for StatementOperatorCompanionHolder.iterator(),
// while LoneComponentCompanionHolder.component2() calls the member, and no destructuring takes a component2 without a component1
interface StatementOperatorCompanionSupertype

class StatementOperatorCompanionHolder {
    companion object : StatementOperatorCompanionSupertype {
        fun iterator(): Iterator<Int> = emptyList<Int>().iterator()
        fun component1(): Int = 0
        fun component2(): Int = 0
    }
}

operator fun StatementOperatorCompanionSupertype.iterator(): Iterator<String> = emptyList<String>().iterator()

operator fun StatementOperatorCompanionSupertype.component1(): String = ""

operator fun StatementOperatorCompanionSupertype.component2(): String = ""

interface LoneComponentCompanionSupertype

class LoneComponentCompanionHolder {
    companion object : LoneComponentCompanionSupertype {
        fun component2(): Int = 0
    }
}

operator fun LoneComponentCompanionSupertype.component2(): String = ""

// an operator extension component27 on the supertype of a companion object of the operators component1 to component26,
// next to its member component27 which is no operator, called only by a destructuring of 27 variables, see #443
interface ManyComponentsCompanionSupertype

class ManyComponentsCompanionHolder {
    companion object : ManyComponentsCompanionSupertype {
        operator fun component1(): Int = 0
        operator fun component2(): Int = 0
        operator fun component3(): Int = 0
        operator fun component4(): Int = 0
        operator fun component5(): Int = 0
        operator fun component6(): Int = 0
        operator fun component7(): Int = 0
        operator fun component8(): Int = 0
        operator fun component9(): Int = 0
        operator fun component10(): Int = 0
        operator fun component11(): Int = 0
        operator fun component12(): Int = 0
        operator fun component13(): Int = 0
        operator fun component14(): Int = 0
        operator fun component15(): Int = 0
        operator fun component16(): Int = 0
        operator fun component17(): Int = 0
        operator fun component18(): Int = 0
        operator fun component19(): Int = 0
        operator fun component20(): Int = 0
        operator fun component21(): Int = 0
        operator fun component22(): Int = 0
        operator fun component23(): Int = 0
        operator fun component24(): Int = 0
        operator fun component25(): Int = 0
        operator fun component26(): Int = 0
        fun component27(): Int = 0
    }
}

operator fun ManyComponentsCompanionSupertype.component27(): String = ""

// an operator extension iterator on the supertype of a companion object, returning a type of hasNext and next which are no operators,
// so that for (x in NoOperatorIteratorCompanionHolder) does not compile, see #443:
// next to a member iterator, which NoOperatorIteratorCompanionHolder.iterator() calls, no call reaches the extension,
// while NoOperatorIteratorLoneHolder.iterator() calls it
interface NoOperatorIteratorCompanionSupertype

class NoOperatorIterator {
    fun hasNext(): Boolean = false
    fun next(): Int = 0
}

class NoOperatorIteratorCompanionHolder {
    companion object : NoOperatorIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

class NoOperatorIteratorLoneHolder {
    companion object : NoOperatorIteratorCompanionSupertype
}

operator fun NoOperatorIteratorCompanionSupertype.iterator(): NoOperatorIterator = NoOperatorIterator()

// operator extensions iterator returning types of no hasNext, or of a hasNext and a next which are no operators,
// next to an operator extension of only one of them, so that for (x in MissingHasNextIteratorCompanionHolder),
// and for (x in HalfExtendedIteratorCompanionHolder) do not compile, see #460:
// next to a member iterator no call reaches the extensions
interface MissingHasNextIteratorCompanionSupertype

class MissingHasNextIterator {
    operator fun next(): Int = 0
}

class MissingHasNextIteratorCompanionHolder {
    companion object : MissingHasNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun MissingHasNextIteratorCompanionSupertype.iterator(): MissingHasNextIterator = MissingHasNextIterator()

interface HalfExtendedIteratorCompanionSupertype

class HalfExtendedIterator {
    fun hasNext(): Boolean = false
    fun next(): Int = 0
}

operator fun HalfExtendedIterator.hasNext(): Boolean = false

class HalfExtendedIteratorCompanionHolder {
    companion object : HalfExtendedIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun HalfExtendedIteratorCompanionSupertype.iterator(): HalfExtendedIterator = HalfExtendedIterator()

// operator extensions iterator returning types whose hasNext is only an operator extension of another module, see #460:
// for (x in InternalHasNextIteratorCompanionHolder) calls the extension iterator, through the internal hasNext,
// while for (x in PrivateHasNextIteratorCompanionHolder), compiling through the private one, fails with NoSuchMethodError
interface InternalHasNextIteratorCompanionSupertype

class InternalHasNextIteratorCompanionHolder {
    companion object : InternalHasNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun InternalHasNextIteratorCompanionSupertype.iterator(): InternalHasNextIterator = InternalHasNextIterator()

interface PrivateHasNextIteratorCompanionSupertype

class PrivateHasNextIteratorCompanionHolder {
    companion object : PrivateHasNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun PrivateHasNextIteratorCompanionSupertype.iterator(): PrivateHasNextIterator = PrivateHasNextIterator()

// operator extensions iterator returning types of another module whose hasNext or next is only an internal member, or an internal extension
// which is no operator, or whose internal operator extension hasNext kotlinc does not call, see #460
interface InternalMemberHasNextIteratorCompanionSupertype

class InternalMemberHasNextIteratorCompanionHolder {
    companion object : InternalMemberHasNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun InternalMemberHasNextIteratorCompanionSupertype.iterator(): InternalMemberHasNextIterator = InternalMemberHasNextIterator()

interface InternalNonOperatorNextIteratorCompanionSupertype

class InternalNonOperatorNextIteratorCompanionHolder {
    companion object : InternalNonOperatorNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun InternalNonOperatorNextIteratorCompanionSupertype.iterator(): InternalNonOperatorNextIterator = InternalNonOperatorNextIterator()

interface NonOperatorHasNextIteratorCompanionSupertype

class NonOperatorHasNextIteratorCompanionHolder {
    companion object : NonOperatorHasNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun NonOperatorHasNextIteratorCompanionSupertype.iterator(): NonOperatorHasNextIterator = NonOperatorHasNextIterator()

interface TwoInternalHasNextIteratorCompanionSupertype

class TwoInternalHasNextIteratorCompanionHolder {
    companion object : TwoInternalHasNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun TwoInternalHasNextIteratorCompanionSupertype.iterator(): TwoInternalHasNextIterator = TwoInternalHasNextIterator()

interface HiddenInternalHasNextIteratorCompanionSupertype

class HiddenInternalHasNextIteratorCompanionHolder {
    companion object : HiddenInternalHasNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun HiddenInternalHasNextIteratorCompanionSupertype.iterator(): HiddenInternalHasNextIterator = HiddenInternalHasNextIterator()

// operator extensions iterator returning types of a member next which is no operator next to an operator extension next,
// which kotlinc calls instead, or of a member hasNext which is no operator taking a context parameter, which it passes over,
// so that for (x in ExtensionNextIteratorCompanionHolder) and for (x in ContextHasNextIteratorCompanionHolder) compile, see #443
interface ExtensionNextIteratorCompanionSupertype

class ExtensionNextIterator {
    operator fun hasNext(): Boolean = false
    fun next(): Int = 0
}

operator fun ExtensionNextIterator.next(): String = ""

class ExtensionNextIteratorCompanionHolder {
    companion object : ExtensionNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun ExtensionNextIteratorCompanionSupertype.iterator(): ExtensionNextIterator = ExtensionNextIterator()

interface ContextHasNextIteratorCompanionSupertype

class ContextHasNextIterator {
    operator fun hasNext(): Boolean = false
    operator fun next(): Int = 0
    context(flag: Boolean)
    fun hasNext(): Boolean = flag
}

class ContextHasNextIteratorCompanionHolder {
    companion object : ContextHasNextIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun ContextHasNextIteratorCompanionSupertype.iterator(): ContextHasNextIterator = ContextHasNextIterator()

// extensions on the supertype of a companion object next to its members of other parameter names, see #443,
// which a call giving the arguments by position reaches, like RenamedParameterCompanionHolder.f(1),
// while RenamedParameterCompanionHolder.f(x = 1) calls the extension, as RenamedParameterCompanionHolder + 1 calls the operator one,
// and next to a getValue which is no operator, called for RenamedParameterCompanionHolder.getValue(null, ::p),
// only val p by RenamedParameterCompanionHolder calling the extension
interface RenamedParameterCompanionSupertype

class RenamedParameterCompanionHolder {
    companion object : RenamedParameterCompanionSupertype {
        fun f(other: Int): Int = 0
        fun plus(other: Int): Int = 0
        fun getValue(thisRef: Any?, property: KProperty<*>): Int = 0
    }
}

fun RenamedParameterCompanionSupertype.f(x: Int): String = ""

operator fun RenamedParameterCompanionSupertype.plus(x: Int): String = ""

operator fun RenamedParameterCompanionSupertype.getValue(thisRef: Any?, property: KProperty<*>): String = ""

// extensions on the supertype of a companion object next to its members which take the arguments also given all by name, see #460:
// next to swapped parameters SwappedParameterCompanionHolder.swapped(x = 1, y = 2) calls the member,
// but SwappedParameterCompanionHolder.swapped(1, y = 2) the extension, as the member is given y twice,
// while next to a member taking them swapped, and one taking y by name only, no call reaches the extension both,
// and next to a vararg, or a property of a function type, SwappedParameterCompanionHolder.spread(1) calls the member,
// but SwappedParameterCompanionHolder.spread(x = 1) the extension
interface SwappedParameterCompanionSupertype

class SwappedParameterCompanionHolder {
    companion object : SwappedParameterCompanionSupertype {
        fun swapped(y: Int, x: Int): Int = 0
        fun both(y: Int, x: Int): Int = 0
        fun both(x: Number, z: Int = 0, y: Number = 0): Int = 0
        fun spread(vararg other: Int): Int = 0
        val invoked: (Int) -> Int get() = { it }
    }
}

fun SwappedParameterCompanionSupertype.swapped(x: Int, y: Int): String = ""

fun SwappedParameterCompanionSupertype.both(x: Int, y: Int): String = ""

fun SwappedParameterCompanionSupertype.spread(x: Int): String = ""

fun SwappedParameterCompanionSupertype.invoked(x: Int): String = ""

// infix operator extensions on the supertype of a companion object, next to its members of their names:
// next to an operator which is not infix, also an inherited one, only InfixOperatorNextToOperatorHolder plus 1 calls the extension,
// as both InfixOperatorNextToOperatorHolder + 1 and InfixOperatorNextToOperatorHolder.plus(1) call the member,
// while next to an infix one which is no operator, or to one which is neither, InfixOperatorNextToInfixHolder + 1 calls it
interface InfixOperatorCompanionSupertype

open class InfixOperatorBase {
    operator fun plus(other: Int): Int = 0
}

class InfixOperatorNextToOperatorHolder {
    companion object : InfixOperatorCompanionSupertype {
        operator fun plus(other: Int): Int = 0
        operator fun get(index: Int): Int = 0
        operator fun invoke(other: Int): Int = 0
    }
}

class InfixOperatorNextToInheritedOperatorHolder {
    companion object : InfixOperatorBase(), InfixOperatorCompanionSupertype
}

class InfixOperatorNextToInfixHolder {
    companion object : InfixOperatorCompanionSupertype {
        infix fun plus(other: Int): Int = 0
    }
}

class InfixOperatorNextToNeitherHolder {
    companion object : InfixOperatorCompanionSupertype {
        fun plus(other: Int): Int = 0
    }
}

// and next to two of them, which together take both forms, InfixOperatorNextToBothHolder + 1 calling the operator,
// InfixOperatorNextToBothHolder plus 1, and InfixOperatorNextToBothHolder.plus(1), the infix one, so that no call reaches the extension
class InfixOperatorNextToBothHolder {
    companion object : InfixOperatorCompanionSupertype {
        operator fun plus(other: Number): Int = 0
        infix fun plus(other: Int): Int = 0
    }
}

infix operator fun InfixOperatorCompanionSupertype.plus(other: Int): Int = 1

infix operator fun InfixOperatorCompanionSupertype.get(index: Int): Int = 1

infix operator fun InfixOperatorCompanionSupertype.invoke(other: Int): Int = 1

// a member no operator, implemented by a Java method, which the compiler takes for an operator,
// so that every call of the operator extension, also lookup[""], calls the member instead
interface KeyLookup {
    fun get(key: String): String
}

abstract class JavaKeyLookupImpl : com.xemantic.kotlin.introspection.test.other.JavaKeyLookup()

fun JavaKeyLookupImpl.lookUp(): String = this[""]

// the same, implemented by a default method of a Java interface
abstract class JavaDefaultKeyLookupImpl : com.xemantic.kotlin.introspection.test.other.JavaDefaultKeyLookup

fun JavaDefaultKeyLookupImpl.lookUp(): String = this[""]

// but the member of KeyLookup, contributed first, is merged with the Java one, no operator, so that lookup[""] calls the extension
abstract class KeyLookupFirstJavaKeyLookupImpl : KeyLookup, com.xemantic.kotlin.introspection.test.other.JavaKeyLookup()

fun KeyLookupFirstJavaKeyLookupImpl.lookUp(): Int = this[""]

// declaring the get(key: String) of KeyLookup again, no operator
interface KeyLookupAgain : KeyLookup {
    override fun get(key: String): String
}

// the Java get(String), contributed first, is merged with the one of KeyLookupAgain, an operator then
abstract class JavaKeyLookupAgainJoin : com.xemantic.kotlin.introspection.test.other.JavaKeyLookup(), KeyLookupAgain

fun JavaKeyLookupAgainJoin.lookUp(): String = this[""]

// but KeyLookup, which KeyLookupAgain declares the member of again, is contributed before the Java get(String),
// so that the member is no operator, and lookup[""] calls the extension
abstract class KeyLookupFirstJavaKeyLookupAgainJoinImpl : KeyLookup, JavaKeyLookupAgainJoin()

fun KeyLookupFirstJavaKeyLookupAgainJoinImpl.lookUp(): Int = this[""]

// the abstract get(String) of a Java interface, contributed first, is merged with the one of KeyLookupAgain, an operator then
abstract class JavaAbstractKeyLookupAgainJoin : com.xemantic.kotlin.introspection.test.other.JavaAbstractKeyLookup, KeyLookupAgain

fun JavaAbstractKeyLookupAgainJoin.lookUp(): String = this[""]

// a get(key: String) unrelated to the one of KeyLookup, no operator
interface OtherKeyLookup {
    fun get(key: String): String
}

// the Java get(String) implementing the one of OtherKeyLookup, contributed first, is merged with the one of KeyLookupAgain,
// an operator then
abstract class JavaOtherKeyLookupAgainJoin : com.xemantic.kotlin.introspection.test.other.JavaOtherKeyLookup(), KeyLookupAgain

fun JavaOtherKeyLookupAgainJoin.lookUp(): String = this[""]

// but KeyLookup, contributed before the Java get(String), heads the members merged, so that the member is no operator,
// though the Java get(String) is contributed before OtherKeyLookup and KeyLookupAgain
abstract class KeyLookupFirstJavaOtherKeyLookupAgainJoinImpl : KeyLookup, JavaOtherKeyLookupAgainJoin()

fun KeyLookupFirstJavaOtherKeyLookupAgainJoinImpl.lookUp(): Int = this[""]

// the get(key: String) of KeyLookup, as an operator
interface OperatorKeyLookup {
    operator fun get(key: String): String
}

// declaring the operator get of OperatorKeyLookup again, without the modifier
interface OperatorKeyLookupAgain : OperatorKeyLookup {
    override fun get(key: String): String
}

abstract class JavaOtherKeyLookupOperatorAgainJoin :
    com.xemantic.kotlin.introspection.test.other.JavaOtherKeyLookup(), OperatorKeyLookupAgain

// the operator get of OperatorKeyLookup, contributed first, heads the members merged with the Java get(String)
// implementing the one of OtherKeyLookup, no operator, so that the member is an operator, and lookup[""] calls it
abstract class OperatorKeyLookupFirstJavaOtherKeyLookupImpl : OperatorKeyLookup, JavaOtherKeyLookupOperatorAgainJoin()

fun OperatorKeyLookupFirstJavaOtherKeyLookupImpl.lookUp(): String = this[""]

// declaring the get of KeyLookup, no operator, and of OperatorKeyLookup again, an operator then, as it overrides an operator
interface KeyLookupOperatorJoin : KeyLookup, OperatorKeyLookup {
    override fun get(key: String): String
}

// the get(key: String) of KeyLookup, no operator, contributed first, though KeyLookupOperatorJoin overrides it,
// heads the members merged, so that the member is no operator, and lookup[""] calls the extension (#425)
interface KeyLookupFirstOperatorJoinImpl : KeyLookup, KeyLookupOperatorJoin

fun KeyLookupFirstOperatorJoinImpl.lookUp(): Int = this[""]

// but the get of KeyLookupOperatorJoin, contributed first, is an operator
interface OperatorJoinFirstKeyLookupImpl : KeyLookupOperatorJoin, KeyLookup

fun OperatorJoinFirstKeyLookupImpl.lookUp(): String = this[""]

interface IntLookup {
    fun get(index: Int): Int
}

operator fun IntLookup.get(index: Int): Long = 0L

// the get(int) of an unrelated Java class, an operator, contributed first, returning the int the get(index: Int) returns too,
// heads the members merged, so that the member is an operator, and lookup[0] calls it (#425)
abstract class JavaIntLookupFirstIntLookupJoin : com.xemantic.kotlin.introspection.test.other.JavaIntLookup(), IntLookup

fun JavaIntLookupFirstIntLookupJoin.lookUp(): Int = this[0]

// but not when contributed after the get(index: Int), no operator
abstract class IntLookupFirstJavaIntLookupJoin : IntLookup, com.xemantic.kotlin.introspection.test.other.JavaIntLookup()

fun IntLookupFirstJavaIntLookupJoin.lookUp(): Long = this[0]

// nor when the Java get(int) returns Integer, an Int!, as the compiler takes the get(index: Int) returning Int then (#425)
abstract class JavaBoxedIntLookupFirstIntLookupJoin : com.xemantic.kotlin.introspection.test.other.JavaBoxedIntLookup(), IntLookup

fun JavaBoxedIntLookupFirstIntLookupJoin.lookUp(): Long = this[0]

interface NullableKeyLookup {
    fun get(key: String): String?
}

// declaring the operator get of OperatorKeyLookup, and the get of NullableKeyLookup, returning String?, again
interface OperatorNullableKeyLookupJoin : OperatorKeyLookup, NullableKeyLookup {
    override fun get(key: String): String
}

// the get of OperatorNullableKeyLookupJoin, an operator, returning String, is more specific than the get of NullableKeyLookup,
// contributed first, so that the member is an operator, and lookup[""] calls it (#425)
interface NullableKeyLookupFirstOperatorJoinImpl : NullableKeyLookup, OperatorNullableKeyLookupJoin

fun NullableKeyLookupFirstOperatorJoinImpl.lookUp(): String = this[""]

interface OperatorGenericLookup<T> {
    operator fun get(key: String): T
}

// the operator get of OperatorGenericLookup<String>, given String by a Java class, returns String!,
// less specific than the String of the get of KeyLookup, no operator, which the compiler takes then,
// whatever the order, so that lookup[""] calls the extension (#425)
abstract class JavaStringOperatorGenericLookupKeyLookupJoin :
    com.xemantic.kotlin.introspection.test.other.JavaStringOperatorGenericLookup(), KeyLookup

fun JavaStringOperatorGenericLookupKeyLookupJoin.lookUp(): Int = this[""]

interface OperatorNullableLookup {
    operator fun get(key: String): String?
}

interface OperatorNullableLookupJoin : OperatorNullableLookup, NullableKeyLookup {
    override fun get(key: String): String?
}

// the get of the Java class returning @NotNull String is more specific than the Kotlin members returning String?,
// an operator, so that lookup[""] calls the member (#425)
abstract class JavaNotNullOperatorNullableLookupJoin :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullOperatorNullableLookup(), OperatorNullableLookupJoin

// also below NullableKeyLookup, no operator, contributed first
abstract class NullableKeyLookupFirstJavaNotNullOperatorNullableLookupJoinImpl : NullableKeyLookup, JavaNotNullOperatorNullableLookupJoin()

fun NullableKeyLookupFirstJavaNotNullOperatorNullableLookupJoinImpl.lookUp(): String? = this[""]

interface StringIterating {
    fun iterator(): Iterator<String>
}

interface OperatorStringIterating {
    operator fun iterator(): Iterator<String>
}

interface StringIteratingOperatorJoin : StringIterating, OperatorStringIterating {
    override fun iterator(): Iterator<String>
}

operator fun StringIterating.iterator(): Iterator<Int> = emptyList<Int>().iterator()

// the iterator() of StringIterating, no operator, contributed first, returning the same Iterator<String>,
// heads the members merged, so that `for (e in iterating)` calls the extension (#425)
interface StringIteratingFirstOperatorJoinImpl : StringIterating, StringIteratingOperatorJoin

fun StringIteratingFirstOperatorJoinImpl.lookUp(): Int {
    for (element in this) return element
    return 0
}

operator fun KeyLookup.get(key: String): Int = 0

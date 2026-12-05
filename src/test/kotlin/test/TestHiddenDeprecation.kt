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

// Declarations deprecated with the HIDDEN level, which cannot be called from the source code,
// like the overloads kept only for the binary compatibility, next to their replacements
class HiddenDeprecationTarget(val value: Int) {

    fun member(): Int = value

    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun member(factor: Int): Int = value * factor

    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun hiddenMember(): Int = value

    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    val hiddenProperty: Int get() = value

    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    var hiddenVariable: Int = 0

    // deprecated with a level other than HIDDEN, which can still be called
    @Deprecated("replaced", level = DeprecationLevel.ERROR)
    fun errorMember(): Int = value

    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    constructor(name: String) : this(name.length)

    constructor(value: Long) : this(value.toInt())

    companion object {
        fun create(): HiddenDeprecationTarget = HiddenDeprecationTarget(0)
        @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
        fun create(value: Int): HiddenDeprecationTarget = HiddenDeprecationTarget(value)
        @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
        const val HIDDEN_CONSTANT: Int = 42
        @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
        @JvmField
        val hiddenField: Int = 42
    }

}

// the only constructor which can be called is hidden
class HiddenOnlyConstructor private constructor(val a: Int) {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    constructor(s: String) : this(s.length)
}

// open, but cannot be subclassed, as its only constructor which is not private is hidden,
// so that its protected members are not part of the API
open class HiddenConstructorOpenClass private constructor(val a: Int) {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    constructor(s: String) : this(s.length)
    protected fun protectedMember() {}
}

fun HiddenDeprecationTarget.extension(): Int = value

@Deprecated("replaced", level = DeprecationLevel.HIDDEN)
fun HiddenDeprecationTarget.extension(factor: Int): Int = value * factor

@Deprecated("replaced", level = DeprecationLevel.HIDDEN)
val HiddenDeprecationTarget.hiddenExtensionProperty: Int get() = value

@Deprecated("replaced", level = DeprecationLevel.HIDDEN)
fun hiddenDeprecationTopLevel(): Int = 42

fun hiddenDeprecationTopLevel(value: Int): Int = value

object HiddenDeprecationExtensions {
    fun HiddenDeprecationTarget.objectExtension(): Int = value
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun HiddenDeprecationTarget.objectExtension(factor: Int): Int = value * factor
}

// the synthetic methods for the annotations of the interface properties are in its DefaultImpls class
interface HiddenDeprecationInterface {
    val visible: Int
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    val hiddenAbstract: Int
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    val hiddenWithGetter: Int get() = 1
}

// only the setter is hidden, so that the property can be read, but not assigned
class HiddenSetterHolder(@set:Deprecated("replaced", level = DeprecationLevel.HIDDEN) var inConstructor: Int) {
    @set:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    var inBody: Int = 0
}

// an override of a var stays a var, as a val cannot override it, even when its setter is hidden
open class HiddenSetterOverrideBase {
    open var value: Int = 0
}

class HiddenSetterOverride : HiddenSetterOverrideBase() {
    override var value: Int = 0
        @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
        set
}

// the same for a protected one, whose setter has the visibility of the property
open class ProtectedHiddenSetterOverrideBase {
    protected open var value: Int = 0
}

open class ProtectedHiddenSetterOverride : ProtectedHiddenSetterOverrideBase() {
    override var value: Int = 0
        @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
        set
}

@set:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
var HiddenSetterHolder.hiddenSetterExtension: Int
    get() = inBody
    set(@Suppress("unused") value) {}

// only the getter is hidden, so that the property can be assigned, but not read
class HiddenGetterVarHolder(@get:Deprecated("replaced", level = DeprecationLevel.HIDDEN) var inConstructor: Int) {
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    var inBody: Int = 0
    // neither read, nor assigned from the outside
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    var withPrivateSetter: Int = 0
        private set
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    @set:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    var withHiddenSetter: Int = 0
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    val hiddenGetterVal: Int = 0
    // deprecated itself too, with a level other than HIDDEN
    @Deprecated("deprecated")
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    var deprecatedWithHiddenGetter: Int = 0
    // can be referred to, but neither read, nor assigned
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    @set:Deprecated("Assign y", level = DeprecationLevel.ERROR)
    var withErrorSetter: Int = 0
}

// the protected setter can be called by the subclasses
open class HiddenGetterVarOpenHolder {
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    var withProtectedSetter: Int = 0
        protected set
}

// an override in a final class, whose protected setter can be called only by the subclasses of the base class,
// so that holder.overridden can be neither read, nor assigned
open class HiddenGetterOverrideBase {
    open var overridden: Int = 0
        protected set
}

class HiddenGetterOverrideHolder : HiddenGetterOverrideBase() {
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override var overridden: Int = 1
        protected set
}

interface HiddenGetterVarInterface {
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    var abstractVar: Int
    @Deprecated("deprecated")
    @get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    var deprecatedVar: Int
}

@get:Deprecated("replaced", level = DeprecationLevel.HIDDEN)
var HiddenGetterVarHolder.hiddenGetterExtension: Int
    get() = 0
    set(@Suppress("unused") value) {}

// compiles, as the setters can still be called
@Suppress("unused")
private fun assignHiddenGetterVars(holder: HiddenGetterVarHolder) {
    holder.inConstructor = 1
    holder.inBody = 1
    holder.hiddenGetterExtension = 1
    @Suppress("DEPRECATION")
    holder.deprecatedWithHiddenGetter = 1
}

annotation class HiddenDeprecationAnnotation(
    val visible: Int = 0,
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    val hidden: Int = 1
)

// only the property is hidden, the parameter without a default value must still be passed
annotation class HiddenDeprecationAnnotationWithoutDefault(
    val visible: Int,
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    val hidden: Int
)

annotation class HiddenDeprecationAnnotationAllHidden(
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    val hidden: Int = 1
)

// an override hidden in a subclass hides the member it overrides too,
// so that holder.member(), or holder.property, of a HiddenOverride does not compile
open class HiddenOverrideBase {
    open fun member(): Int = 0
    open val property: Int = 0
}

open class HiddenOverride : HiddenOverrideBase() {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun member(): Int = 1
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override val property: Int = 1
}

// inheriting the hidden overrides, so that neither can be called on it either
class HiddenOverrideSub : HiddenOverride()

// while the compiler reports no hidden deprecation of an override of a member of kotlin.Any,
// so that anyOverride.toString() and anyOverrideSub.toString() compile
interface HiddenAnyOverride {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun toString(): String
}

abstract class HiddenAnyOverrideSub : HiddenAnyOverride

// but it does of an override of equals, which kotlinc 2.4 rejects equalsOverride.equals(null) of, unchecked by the build
interface HiddenAnyEqualsOverride {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun equals(other: Any?): Boolean
}

abstract class HiddenAnyEqualsOverrideSub : HiddenAnyEqualsOverride

// also of an override of toString() of a value class, whose JVM method is mangled, so that valueToString.toString() compiles
@JvmInline
value class HiddenAnyOverrideValue(val value: String) {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun toString(): String = value
}

// the members of the same signature merged from several supertypes, one of them hidden:
// the compiler picks the one of the most specific return type, or else the one of the first direct supertype,
// in the order of declaration, and none can be called when the picked one is hidden
interface HiddenMergedRoot {
    fun f(): Int
}

interface HiddenMergedLeft : HiddenMergedRoot {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun f(): Int
}

interface HiddenMergedRight : HiddenMergedRoot {
    override fun f(): Int
}

// join.f() does not compile
interface HiddenMergedJoin : HiddenMergedLeft, HiddenMergedRight

interface HiddenMergedJoinReversed : HiddenMergedRight, HiddenMergedLeft

// a visible override of the hidden one, which the compiler still does not prefer over the hidden one of the first supertype
interface HiddenMergedRestored : HiddenMergedLeft {
    override fun f(): Int
}

interface HiddenMergedRestoredSub : HiddenMergedRestored

// join.f() does not compile
interface HiddenMergedJoinRestored : HiddenMergedLeft, HiddenMergedRestored

// join.f() does not compile
interface HiddenMergedJoinRestoredSub : HiddenMergedLeft, HiddenMergedRestoredSub

interface HiddenMergedJoinRestoredSubReversed : HiddenMergedRestoredSub, HiddenMergedLeft

// the visible override of a more specific return type wins in either order
interface HiddenMergedAnyRoot {
    fun h(): Any
}

interface HiddenMergedAnyLeft : HiddenMergedAnyRoot {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(): Any
}

interface HiddenMergedStringRight : HiddenMergedAnyRoot {
    override fun h(): String
}

interface HiddenMergedSpecificJoin : HiddenMergedAnyLeft, HiddenMergedStringRight

interface HiddenMergedSpecificJoinReversed : HiddenMergedStringRight, HiddenMergedAnyLeft

// unrelated to the hidden override of the superclass, holder.member() does not compile
interface HiddenMergedMember {
    fun member(): Int
}

class HiddenMergedOverride : HiddenOverride(), HiddenMergedMember

// with the type arguments of the supertypes substituted, join.g("") does not compile
interface HiddenMergedGeneric<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun g(x: T)
}

interface HiddenMergedString {
    fun g(x: String)
}

interface HiddenMergedGenericJoin : HiddenMergedGeneric<String>, HiddenMergedString

// holder.o("") does not compile
open class HiddenMergedGenericClass<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    open fun o(x: T) {}
}

interface HiddenMergedStringParameter {
    fun o(x: String)
}

class HiddenMergedGenericClassJoin : HiddenMergedGenericClass<String>(), HiddenMergedStringParameter

class HiddenMergedGenericClassJoinReversed : HiddenMergedStringParameter, HiddenMergedGenericClass<String>()

// the same signature as written, but not with the type arguments substituted, so holder.f(1) compiles,
// the bound telling apart the JVM signatures, so that the class does not override the final method on the JVM
abstract class HiddenMergedArgumentsA<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun f(@Suppress("unused") x: T) {}
}

interface HiddenMergedArgumentsB<T : Number> {
    fun f(@Suppress("unused") x: T) {}
}

class HiddenMergedArguments : HiddenMergedArgumentsA<String>(), HiddenMergedArgumentsB<Int>

// the hidden member contributed through an intermediate supertype, which picks it as the first of its own supertypes,
// so that nested.f() does not compile, neither on its subtypes
interface HiddenMergedVia : HiddenMergedLeft

interface HiddenMergedNested : HiddenMergedVia, HiddenMergedRight

interface HiddenMergedNestedSub : HiddenMergedNested

interface HiddenMergedOther

interface HiddenMergedNestedJoin : HiddenMergedNested, HiddenMergedOther

// the same through a superclass, holder.f() does not compile
abstract class HiddenMergedLeftClass : HiddenMergedLeft

abstract class HiddenMergedClassJoin : HiddenMergedLeftClass(), HiddenMergedRight

abstract class HiddenMergedClassJoinSub : HiddenMergedClassJoin()

// a property, join.p does not compile
interface HiddenMergedPropertyRoot {
    val p: Int
}

interface HiddenMergedPropertyLeft : HiddenMergedPropertyRoot {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override val p: Int
}

interface HiddenMergedPropertyRight : HiddenMergedPropertyRoot {
    override val p: Int
}

interface HiddenMergedPropertyJoin : HiddenMergedPropertyLeft, HiddenMergedPropertyRight

// the hidden member of the more specific return type wins over the visible one of the first supertype,
// so that join.h() does not compile
interface HiddenMergedHiddenStringLeft : HiddenMergedAnyRoot {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun h(): String
}

interface HiddenMergedAnyRight : HiddenMergedAnyRoot {
    override fun h(): Any
}

interface HiddenMergedHiddenSpecificJoin : HiddenMergedAnyRight, HiddenMergedHiddenStringLeft

// the extension is called, as the member picked is hidden
interface HiddenMergedExtended : HiddenMergedLeft, HiddenMergedRight

fun HiddenMergedExtended.f(): String = ""

// the same for an extension on a type parameter pinned to the final class, which an inherited member would shadow
interface HiddenMergedSelf<T>

class HiddenMergedPinned : HiddenOverride(), HiddenMergedMember, HiddenMergedSelf<HiddenMergedPinned>

fun <T : HiddenMergedSelf<T>> T.member(): String = ""

// the visible member of the first direct supertype, which the hidden one of the second overrides, is still picked,
// so that join.f() compiles, while reversed.f() does not
interface HiddenMergedOverriddenJoin : HiddenMergedRoot, HiddenMergedLeft

interface HiddenMergedOverriddenJoinReversed : HiddenMergedLeft, HiddenMergedRoot

// the same with the hidden one contributed through an intermediate supertype, also on a subtype, and through a superclass
interface HiddenMergedOverriddenVia : HiddenMergedRoot, HiddenMergedVia

interface HiddenMergedOverriddenViaSub : HiddenMergedOverriddenVia

abstract class HiddenMergedOverriddenClassJoin : HiddenMergedRoot, HiddenMergedLeftClass()

abstract class HiddenMergedOverriddenClassJoinReversed : HiddenMergedLeftClass(), HiddenMergedRoot

// the hidden override declared by a supertype which is not part of the API still hides the member it overrides,
// so that neither hiddenClass.f(), nor internal.f() compiles
@Deprecated("replaced", level = DeprecationLevel.HIDDEN)
interface HiddenMergedHiddenClassLeft : HiddenMergedRoot {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun f(): Int
}

@Suppress("DEPRECATION_ERROR")
interface HiddenMergedHiddenClassSub : HiddenMergedHiddenClassLeft

internal interface HiddenMergedInternalLeft : HiddenMergedRoot {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun f(): Int
}

@Suppress("EXPOSED_SUPER_INTERFACE")
interface HiddenMergedInternalSub : HiddenMergedInternalLeft

// while a visible override declared by a supertype which is not part of the API stops the hidden one it overrides,
// the member it overrides standing for it, so that restored.f(), restoredClass.f() and restoredLeft.f() compile
internal interface HiddenMergedInternalRestored : HiddenMergedInternalLeft {
    override fun f(): Int
}

@Suppress("EXPOSED_SUPER_INTERFACE")
interface HiddenMergedInternalRestoredSub : HiddenMergedInternalRestored

@Deprecated("replaced", level = DeprecationLevel.HIDDEN)
abstract class HiddenMergedHiddenLeftClass : HiddenMergedRoot {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    abstract override fun f(): Int
}

@Suppress("DEPRECATION_ERROR")
@Deprecated("replaced", level = DeprecationLevel.HIDDEN)
abstract class HiddenMergedHiddenRestoredClass : HiddenMergedHiddenLeftClass() {
    override fun f(): Int = 1
}

@Suppress("DEPRECATION_ERROR")
abstract class HiddenMergedHiddenRestoredClassSub : HiddenMergedHiddenRestoredClass()

internal interface HiddenMergedInternalRestoredLeft : HiddenMergedLeft {
    override fun f(): Int
}

@Suppress("EXPOSED_SUPER_INTERFACE")
interface HiddenMergedInternalRestoredLeftSub : HiddenMergedInternalRestoredLeft

// the same for the override of a Java method, standing for it, so that internalThread.run() compiles
internal abstract class HiddenMergedInternalThread : Thread() {
    override fun run() {}
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedInternalThreadSub : HiddenMergedInternalThread()

// of the modality of the override, the final one of HiddenMergedInternalFinalThread, which kotlinc 2.4 does not let
// a subclass override, unchecked by the build, or the open one of HiddenMergedInternalCallable, overridden below
internal open class HiddenMergedInternalFinalThread : Thread() {
    final override fun run() {}
}

@Suppress("EXPOSED_SUPER_CLASS")
open class HiddenMergedInternalFinalThreadSub : HiddenMergedInternalFinalThread()

internal abstract class HiddenMergedInternalCallable : java.util.concurrent.Callable<String> {
    override fun call(): String = ""
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedInternalCallableSub : HiddenMergedInternalCallable()

abstract class HiddenMergedInternalCallableOverride : HiddenMergedInternalCallableSub() {
    override fun call(): String = "overridden"
}

// and so is a Kotlin member standing for the visible override of a supertype which is not part of the API,
// which kotlinc 2.4 lets a subclass override, of the open f() of HiddenMergedInternalImplemented,
// but not of the final f() of HiddenMergedInternalFinalOverride, get(index) of HiddenMergedInternalFinalGet,
// and run() of HiddenMergedInternalFinalThreadOverride, unchecked by the build
interface HiddenMergedImplementedRoot {
    fun f(): Int
}

internal abstract class HiddenMergedInternalImplemented : HiddenMergedImplementedRoot {
    override fun f(): Int = 1
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedInternalImplementedSub : HiddenMergedInternalImplemented()

abstract class HiddenMergedImplementedOverride : HiddenMergedInternalImplementedSub() {
    override fun f(): Int = 2
}

abstract class HiddenMergedOpenBase {
    open fun f() {}
}

internal abstract class HiddenMergedInternalFinalOverride : HiddenMergedOpenBase() {
    final override fun f() {}
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedInternalFinalOverrideSub : HiddenMergedInternalFinalOverride()

internal abstract class HiddenMergedInternalFinalGet : AbstractList<String>() {
    final override fun get(index: Int): String = ""
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedInternalFinalGetSub : HiddenMergedInternalFinalGet()

open class HiddenMergedOverridingThread : Thread() {
    override fun run() {}
}

internal open class HiddenMergedInternalFinalThreadOverride : HiddenMergedOverridingThread() {
    final override fun run() {}
}

@Suppress("EXPOSED_SUPER_CLASS")
open class HiddenMergedInternalFinalThreadOverrideSub : HiddenMergedInternalFinalThreadOverride()

// and the Java method implemented by a member with a body of an internal interface, not abstract,
// so that a subclass of HiddenMergedInternalDefaultRunSub, or of HiddenMergedInternalDefaultRunAbstractSub,
// need not override run()
internal interface HiddenMergedInternalDefaultRun : Runnable {
    override fun run() {}
}

@Suppress("EXPOSED_SUPER_INTERFACE")
open class HiddenMergedInternalDefaultRunSub : HiddenMergedInternalDefaultRun

@Suppress("EXPOSED_SUPER_INTERFACE")
abstract class HiddenMergedInternalDefaultRunAbstractSub : HiddenMergedInternalDefaultRun

class HiddenMergedInternalDefaultRunConcrete : HiddenMergedInternalDefaultRunAbstractSub()

internal interface HiddenMergedInternalDefaultSupplier : java.util.function.Supplier<String> {
    override fun get(): String = ""
}

@Suppress("EXPOSED_SUPER_INTERFACE")
open class HiddenMergedInternalDefaultSupplierSub : HiddenMergedInternalDefaultSupplier

// the override of an internal superclass wins over the one of an internal interface, whatever the order of the supertypes,
// like the abstract f() of HiddenMergedInternalReabstracted over the member with a body of HiddenMergedInternalDefaultF,
// so that a subclass of HiddenMergedInternalReabstractedSub has to override f(), unchecked by the build,
// or the f() of HiddenMergedInternalImplemented over the abstract one of HiddenMergedInternalRedeclared
internal abstract class HiddenMergedInternalReabstracted : HiddenMergedImplementedRoot {
    abstract override fun f(): Int
}

internal interface HiddenMergedInternalDefaultF : HiddenMergedImplementedRoot {
    override fun f(): Int = 1
}

@Suppress("EXPOSED_SUPER_CLASS", "EXPOSED_SUPER_INTERFACE")
abstract class HiddenMergedInternalReabstractedSub : HiddenMergedInternalDefaultF, HiddenMergedInternalReabstracted()

@Suppress("EXPOSED_SUPER_CLASS", "EXPOSED_SUPER_INTERFACE")
abstract class HiddenMergedInternalReabstractedClassFirstSub : HiddenMergedInternalReabstracted(), HiddenMergedInternalDefaultF

interface HiddenMergedImplementedPropertyRoot {
    val x: Int
}

internal abstract class HiddenMergedInternalReabstractedProperty : HiddenMergedImplementedPropertyRoot {
    abstract override val x: Int
}

internal interface HiddenMergedInternalDefaultProperty : HiddenMergedImplementedPropertyRoot {
    override val x: Int get() = 1
}

@Suppress("EXPOSED_SUPER_CLASS", "EXPOSED_SUPER_INTERFACE")
abstract class HiddenMergedInternalReabstractedPropertySub :
    HiddenMergedInternalDefaultProperty, HiddenMergedInternalReabstractedProperty()

internal interface HiddenMergedInternalRedeclared : HiddenMergedImplementedRoot {
    override fun f(): Int
}

@Suppress("EXPOSED_SUPER_CLASS", "EXPOSED_SUPER_INTERFACE")
abstract class HiddenMergedInternalRedeclaredSub : HiddenMergedInternalRedeclared, HiddenMergedInternalImplemented()

class HiddenMergedInternalRedeclaredConcrete : HiddenMergedInternalRedeclaredSub()

// and over the redeclaration of an interface which is part of the API, which it implements
interface HiddenMergedImplementedRedeclaring : HiddenMergedImplementedRoot {
    override fun f(): Int
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedInternalImplementedRedeclaringSub : HiddenMergedInternalImplemented(), HiddenMergedImplementedRedeclaring

class HiddenMergedInternalImplementedRedeclaringConcrete : HiddenMergedInternalImplementedRedeclaringSub()

// unless a public class below the internal one overrides it again, like abstract, so that a subclass
// of HiddenMergedReabstractingRedeclaringSub has to override f(), unchecked by the build, or final,
// which a subclass of HiddenMergedFinalRedeclaringSub cannot override, unchecked by the build,
// or open, implementing the abstract f() of HiddenMergedInternalAbstract, which a subclass of HiddenMergedImplementingRedeclaringSub
// need not override, whatever the order of the supertypes
@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedReabstracting : HiddenMergedInternalImplemented() {
    abstract override fun f(): Int
}

abstract class HiddenMergedReabstractingRedeclaringSub : HiddenMergedImplementedRedeclaring, HiddenMergedReabstracting()

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedFinalImplemented : HiddenMergedInternalImplemented() {
    final override fun f(): Int = 2
}

abstract class HiddenMergedFinalRedeclaringSub : HiddenMergedImplementedRedeclaring, HiddenMergedFinalImplemented()

internal abstract class HiddenMergedInternalAbstract {
    abstract fun f(): Int
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedImplementing : HiddenMergedInternalAbstract() {
    override fun f(): Int = 1
}

abstract class HiddenMergedImplementingRedeclaringSub : HiddenMergedImplementedRoot, HiddenMergedImplementing()

class HiddenMergedImplementingRedeclaringConcrete : HiddenMergedImplementingRedeclaringSub()

interface HiddenMergedImplementedPropertyRedeclaring : HiddenMergedImplementedPropertyRoot {
    override val x: Int
}

internal abstract class HiddenMergedInternalImplementedProperty : HiddenMergedImplementedPropertyRoot {
    override val x: Int = 1
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedReabstractingProperty : HiddenMergedInternalImplementedProperty() {
    abstract override val x: Int
}

abstract class HiddenMergedReabstractingPropertyRedeclaringSub :
    HiddenMergedImplementedPropertyRedeclaring, HiddenMergedReabstractingProperty()

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedFinalImplementedProperty : HiddenMergedInternalImplementedProperty() {
    final override val x: Int = 2
}

abstract class HiddenMergedFinalPropertyRedeclaringSub :
    HiddenMergedImplementedPropertyRedeclaring, HiddenMergedFinalImplementedProperty()

internal abstract class HiddenMergedInternalAbstractProperty {
    abstract val x: Int
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedImplementingProperty : HiddenMergedInternalAbstractProperty() {
    override val x: Int = 1
}

abstract class HiddenMergedImplementingPropertyRedeclaringSub : HiddenMergedImplementedPropertyRoot, HiddenMergedImplementingProperty()

class HiddenMergedImplementingPropertyRedeclaringConcrete : HiddenMergedImplementingPropertyRedeclaringSub()

// the same with the class first, whose member is listed then
abstract class HiddenMergedReabstractingClassFirstSub : HiddenMergedReabstracting(), HiddenMergedImplementedRedeclaring

abstract class HiddenMergedFinalClassFirstSub : HiddenMergedFinalImplemented(), HiddenMergedImplementedRedeclaring

abstract class HiddenMergedImplementingClassFirstSub : HiddenMergedImplementing(), HiddenMergedImplementedRoot

abstract class HiddenMergedReabstractingPropertyClassFirstSub :
    HiddenMergedReabstractingProperty(), HiddenMergedImplementedPropertyRedeclaring

abstract class HiddenMergedFinalPropertyClassFirstSub :
    HiddenMergedFinalImplementedProperty(), HiddenMergedImplementedPropertyRedeclaring

abstract class HiddenMergedImplementingPropertyClassFirstSub : HiddenMergedImplementingProperty(), HiddenMergedImplementedPropertyRoot

// and over the implementation of a Java class above it, which kotlinc 2.4 does not let a subclass override, unchecked by the build
internal abstract class HiddenMergedInternalFinalToInt : java.util.concurrent.atomic.AtomicInteger() {
    final override fun toInt(): Int = 0
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedInternalFinalToIntSub : HiddenMergedInternalFinalToInt()

internal abstract class HiddenMergedInternalFinalJavaGet : java.util.AbstractList<String>() {
    final override fun get(index: Int): String = ""
}

@Suppress("EXPOSED_SUPER_CLASS")
abstract class HiddenMergedInternalFinalJavaGetSub : HiddenMergedInternalFinalJavaGet()

// the hidden member of the same JVM signature as the Java method of the first direct supertype does not hide it,
// so that join.run() compiles, while reversed.run() calls the run scope function instead
interface HiddenMergedRun {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun run()
}

abstract class HiddenMergedRunJoin : Runnable, HiddenMergedRun

abstract class HiddenMergedRunJoinReversed : HiddenMergedRun, Runnable

abstract class HiddenMergedRunThread : Thread(), HiddenMergedRun

// the same when the hidden member overrides the Java method, which is still picked of the first direct supertype
interface HiddenMergedRunOverride : Runnable {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun run()
}

abstract class HiddenMergedRunOverrideJoin : Runnable, HiddenMergedRunOverride

abstract class HiddenMergedRunOverrideJoinReversed : HiddenMergedRunOverride, Runnable

// of a platform return type, like the V! of call(), or the Thread! of newThread(r), the Java member loses to the hidden one,
// equally specific, though declared first, so that neither join.call(), nor join.newThread(r) compiles
interface HiddenMergedCall : java.util.concurrent.Callable<String> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun call(): String
}

abstract class HiddenMergedCallJoin : java.util.concurrent.Callable<String>, HiddenMergedCall

interface HiddenMergedNullableCall : java.util.concurrent.Callable<String> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun call(): String?
}

abstract class HiddenMergedNullableCallJoin : java.util.concurrent.Callable<String>, HiddenMergedNullableCall

interface HiddenMergedThreadFactory : java.util.concurrent.ThreadFactory {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun newThread(r: Runnable): Thread
}

abstract class HiddenMergedThreadFactoryJoin : java.util.concurrent.ThreadFactory, HiddenMergedThreadFactory

// while the V! of call() of Callable<String?> is String?, no platform type, as of a nullable type argument,
// so that the Java member, declared first, is picked, and join.call() compiles
interface HiddenMergedNullableArgumentCall : java.util.concurrent.Callable<String?> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun call(): String?
}

abstract class HiddenMergedNullableArgumentCallJoin :
    java.util.concurrent.Callable<String?>, HiddenMergedNullableArgumentCall

// while the get() of Supplier, which Kotlin enhances not to return a platform type, is still picked, so that join.get() compiles
interface HiddenMergedSupplier : java.util.function.Supplier<String> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun get(): String
}

abstract class HiddenMergedSupplierJoin : java.util.function.Supplier<String>, HiddenMergedSupplier

// a Java method overriding the enhanced one does not inherit the enhancement, and neither does an overload,
// so that it returns a platform type, losing to the hidden member, and join.get(), join.apply(""), nor reversed.apply("") compile
abstract class HiddenMergedJavaSupplierJoin :
    com.xemantic.kotlin.introspection.test.other.JavaHiddenMergedSupplier, HiddenMergedSupplier

// also a Java method overriding the enhanced one by the same JVM descriptor, so that join.get() does not compile
abstract class HiddenMergedJavaRedeclaredSupplierJoin :
    com.xemantic.kotlin.introspection.test.other.JavaRedeclaredSupplier<String>, HiddenMergedSupplier

// also a JDK method inherited through a Java class not declaring it again, so that join.get() does not compile
abstract class HiddenMergedJavaInheritedSupplierJoin :
    com.xemantic.kotlin.introspection.test.other.JavaInheritingSupplier<String>(), HiddenMergedSupplier

// unless the JDK method is inherited directly too, whatever the order of the supertypes, so that join.get() compiles
abstract class HiddenMergedJavaInheritedDirectSupplierJoin :
    com.xemantic.kotlin.introspection.test.other.JavaInheritingSupplier<String>(), java.util.function.Supplier<String>,
    HiddenMergedSupplier

// a suspend function type merged with a hidden invoke of another supertype, picked as the first one, so that join(1) compiles
interface HiddenMergedSuspendInvoke : suspend (Int) -> String {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override suspend fun invoke(p1: Int): String
}

abstract class HiddenMergedSuspendInvokeJoin : suspend (Int) -> String, HiddenMergedSuspendInvoke

interface HiddenPrimitivePut {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun put(key: Int): String
}

abstract class HiddenPrimitiveBoxedJavaPutJoin : com.xemantic.kotlin.introspection.test.other.JavaBoxedPut(), HiddenPrimitivePut

abstract class HiddenPrimitiveGenericBoxedJavaPutJoin : com.xemantic.kotlin.introspection.test.other.JavaIntegerPut(), HiddenPrimitivePut

abstract class HiddenPrimitiveNotNullBoxedJavaPutJoin : com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPut(), HiddenPrimitivePut

interface HiddenPrimitiveGenericPutJoin : HiddenPrimitivePut, GenericPut<Int>

abstract class PrimitiveAndBoxedJavaHiddenPut : com.xemantic.kotlin.introspection.test.other.JavaPrimitiveAndBoxedHiddenPut()

// the hidden put(key: Int) of HiddenPrimitivePut is grouped with the put(t: T) of GenericPut<Int>, and picked of them,
// apart from the put(Integer) of JavaIntegerPutOverride, which overrides the put(T) of JavaGenericPut
abstract class OverridingGenericBoxedJavaHiddenGenericPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerPutOverride(), HiddenPrimitivePut, GenericPut<Int>

// the hidden put(key: Int) of HiddenPrimitivePut is picked of the ones grouped with the put(key: Int) of PrimitivePut,
// which the put(int) of JavaPrimitivePutImplementation implements, so that the put(@NotNull Integer) below is called
abstract class HiddenPrimitiveNotNullBoxedJavaPutBelowJoin :
    HiddenPrimitivePut, com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutBelow()

// the hidden put(key: Int) of HiddenPrimitivePut, between the two, hides neither of the others
abstract class GenericBoxedJavaHiddenGenericPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerPut(), HiddenPrimitivePut, GenericPut<Int>

// the put(t: T) of GenericPut<Int> is picked of the ones merged with the put(int) of the Java class, which implements it,
// though the hidden put(key: Int) of HiddenPrimitivePut overrides the put(int) on the JVM, and is called in place of its put(@NotNull Integer)
abstract class PrimitiveAndNotNullBoxedJavaGenericHiddenPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaPrimitiveAndNotNullBoxedPut(), GenericPut<Int>, HiddenPrimitivePut

interface HiddenNullablePrimitivePut {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun put(key: Int?): String
}

// the hidden put(key: Int?) of HiddenNullablePrimitivePut, returning String, is picked over the put(Integer) of JavaBoxedPutBelow,
// a method of its own, returning the platform type String!, so that put(null) does not compile
abstract class BoxedJavaPutBelowHiddenNullablePutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelow(), HiddenNullablePrimitivePut

interface HiddenPrimitivePutRedeclaring : HiddenPrimitivePut

abstract class BoxedJavaPutBelowHiddenInterface : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutBelowHiddenInterface()

interface HiddenGenericPut<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun put(t: T): String
}

abstract class PrimitiveJavaHiddenGenericPutJoin : com.xemantic.kotlin.introspection.test.other.JavaPrimitivePut(), HiddenGenericPut<Int>

// the hidden put(t: T) given Int is kept apart from the put(Integer) of the Java class, which overrides the one given Integer,
// taking its names, whatever the order
abstract class HiddenGenericPutBoxedJavaPutJoin :
    HiddenGenericPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenGenericPut()

fun HiddenGenericPutBoxedJavaPutJoin.putNull(): String = put(t = null)

abstract class BoxedJavaPutHiddenGenericPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenGenericPut(), HiddenGenericPut<Int>

fun BoxedJavaPutHiddenGenericPutJoin.putNull(): String = put(t = null)

// but given Int! through a Java interface passing its type variable on, it is merged with the put(Integer),
// the one contributed first winning, the hidden one here
abstract class GenericJavaHiddenPutBoxedJavaPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaGenericHiddenPutInterface<Int>,
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenGenericPut()

// and the put(Integer) here, its return type taken from the hidden member it overrides
abstract class BoxedJavaPutGenericJavaHiddenPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenGenericPut(),
    com.xemantic.kotlin.introspection.test.other.JavaGenericHiddenPutInterface<Int>

fun BoxedJavaPutGenericJavaHiddenPutJoin.putNull(): String = put(t = null)

// also of a Java class marked by @NullMarked, giving Integer as not nullable, which the put(Integer) overrides, taking its names
abstract class NullMarkedBoxedJavaPutOverHiddenImpl : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedBoxedPutOverHiddenGenericPut()

fun NullMarkedBoxedJavaPutOverHiddenImpl.putNamed(): String = put(t = 1)

abstract class HiddenGenericPutNullMarkedBoxedJavaPutJoin :
    HiddenGenericPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaNullMarkedBoxedPutOverHiddenGenericPut()

fun HiddenGenericPutNullMarkedBoxedJavaPutJoin.putNamed(): String = put(t = 1)

abstract class HiddenGenericPutNullMarkedNullableBoxedJavaPutJoin :
    HiddenGenericPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaNullMarkedNullableBoxedPutOverHiddenGenericPut()

fun HiddenGenericPutNullMarkedNullableBoxedJavaPutJoin.putNull(): String = put(t = null)

abstract class HiddenGenericPutNullMarkedDefaultBoxedJavaPutJoin :
    HiddenGenericPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaNullMarkedDefaultBoxedPutOverHiddenGenericPut

fun HiddenGenericPutNullMarkedDefaultBoxedJavaPutJoin.putNamed(): String = put(t = 1)

// the Int a Kotlin interface gives through a Java interface marked by @NullMarked, passing it on, is merged with the put(Integer)
// of a Java class, the hidden member, contributed first, winning
interface NullMarkedPassingKotlinPut<X : Any> : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedPassingHiddenPut<X>

interface NullMarkedPassedIntPut : NullMarkedPassingKotlinPut<Int>

abstract class NullMarkedPassedIntBoxedJavaPutJoin :
    NullMarkedPassedIntPut, com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenGenericPut()

// and overridden by the put(Integer) of a Java class implementing it, taking its names
interface NullMarkedPassingIntPut : com.xemantic.kotlin.introspection.test.other.JavaNullMarkedPassingHiddenPut<Int>

abstract class NullMarkedBoxedJavaPutOverNullMarkedPassedIntImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNullMarkedBoxedPutOverNullMarkedPassedInt()

fun NullMarkedBoxedJavaPutOverNullMarkedPassedIntImpl.putNamed(): String = put(t = 1)

interface HiddenIntGenericPut : HiddenGenericPut<Int>

// the put(Integer) of a Java class implementing the hidden put(t: T) given Int by a Kotlin interface, named first,
// is kept apart from it, a Java method of its own, which no call can name the parameters of
abstract class HiddenGenericPutBoxedJavaPutOverHiddenIntJoin :
    HiddenGenericPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenIntAndGenericPut()

fun HiddenGenericPutBoxedJavaPutOverHiddenIntJoin.putNull(): String = put(null)

interface HiddenGenericPutPassing<X> : HiddenGenericPut<X>

interface HiddenPassedIntGenericPut : HiddenGenericPutPassing<Int>

// also given Int through a Kotlin interface passing its type parameter on
abstract class HiddenGenericPutNullableBoxedJavaPutOverHiddenPassedIntJoin :
    HiddenGenericPut<Int>, com.xemantic.kotlin.introspection.test.other.JavaNullableBoxedPutOverHiddenPassedIntAndGenericPut()

fun HiddenGenericPutNullableBoxedJavaPutOverHiddenPassedIntJoin.putNull(): String = put(null)

// the put(Integer) of a Java class implementing the hidden put(t: T) given Integer first, and given Int by a Kotlin interface,
// overrides it, taking its names, and Int, which both paths agree on, as Integer is a platform type, so that put(null) does not compile
abstract class BoxedJavaPutOverGenericAndHiddenIntImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverGenericAndHiddenIntPut()

fun BoxedJavaPutOverGenericAndHiddenIntImpl.putNamed(): String = put(t = 1)

interface HiddenNullableIntGenericPut : HiddenGenericPut<Int?>

// while the put(@NotNull Integer) of a Java class implementing the hidden put(t: T) given Int? takes Int!, as they disagree
abstract class NotNullBoxedJavaPutOverHiddenNullableIntImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutOverHiddenNullableIntPut()

fun NotNullBoxedJavaPutOverHiddenNullableIntImpl.putNull(): String = put(t = null)

// the put(Integer) overrides the hidden put(t: T) reached first, depth-first, through the Java interface marked by @NullMarked,
// though reached by a shorter path through Kotlin interfaces only, given Int, taking Int, which both paths agree on
abstract class BoxedJavaPutOverNullMarkedPassedAndHiddenPassedIntImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverNullMarkedPassedAndHiddenPassedInt()

fun BoxedJavaPutOverNullMarkedPassedAndHiddenPassedIntImpl.putNamed(): String = put(t = 1)

// the Integer a Java class gives to a Kotlin interface passing it on to a Java interface marked by @NullMarked stays a platform type
abstract class BoxedJavaPutOverKotlinNullMarkedPassingImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverKotlinNullMarkedPassingPut()

fun BoxedJavaPutOverKotlinNullMarkedPassingImpl.putNull(): String = put(t = null)

// and so does the one given directly to a Java interface marked by @NullMarked, of a nullable bound
abstract class BoxedJavaPutOverNullMarkedNullableBoundPassingImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverNullMarkedNullableBoundPassingPut()

fun BoxedJavaPutOverNullMarkedNullableBoundPassingImpl.putNull(): String = put(t = null)

interface HiddenStringGenericPut : HiddenGenericPut<String>

// while the put(@Nullable String) of a Java class implementing the hidden put(t: T) given String by a Kotlin interface overrides it
abstract class NullableStringJavaPutOverHiddenStringPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNullableStringPutOverHiddenStringPut()

fun NullableStringJavaPutOverHiddenStringPutImpl.putNull(): String = put(t = null)

// the put(Integer) of the Java class overrides the hidden put(t: T) of HiddenGenericPut<Integer>, a synthetic method of no generic signature,
// and the visible one of GenericPut<Integer>, both given a platform type, so that it takes Int!
abstract class BoxedJavaPutOverHiddenAndGenericPutImpl : com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenAndGenericPut()

fun BoxedJavaPutOverHiddenAndGenericPutImpl.putNull(): String = put(null)

interface HiddenNullableTypeGenericPut<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun put(t: T?): String
}

// the put(Integer) of the Java class overrides the hidden put(t: T?), taking Int? whatever T is given,
// and the put(t: T) of GenericPut<@NotNull Integer>, taking Int, which disagree, so that it takes Int!
abstract class BoxedJavaPutOverHiddenNullableTypeAndNotNullGenericPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenNullableTypeAndNotNullGenericPut()

class BoxedJavaPutOverHiddenNullableTypeAndNotNullGenericPutConcrete : BoxedJavaPutOverHiddenNullableTypeAndNotNullGenericPutImpl()

fun BoxedJavaPutOverHiddenNullableTypeAndNotNullGenericPutImpl.putNull(): String = put(null)

// the same, the put(@NotNull Integer) of the Java class disagreeing with the hidden put(t: T?)
abstract class NotNullBoxedJavaPutOverHiddenNullableTypeAndNotNullGenericPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutOverHiddenNullableTypeAndNotNullGenericPut()

fun NotNullBoxedJavaPutOverHiddenNullableTypeAndNotNullGenericPutImpl.putNull(): String = put(null)

// a Kotlin class joining the hidden put(t: T?) with the put(t: T) of GenericPut, one member there,
// which the put(@NotNull Integer) of a Java subclass overrides, taking Int as annotated
abstract class HiddenNullableTypeGenericPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerGenericPutClass(), GenericPut<Int>, HiddenNullableTypeGenericPut<Int>

abstract class NotNullBoxedJavaPutBelowHiddenNullableTypeJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutBelowHiddenNullableTypeJoin()

// a Kotlin class joining the put(t: T) of GenericPut<Integer>, given by its Java superclass, with the ones of GenericCharSequencePut<Int>
// and of the hidden HiddenGenericPut<Int>, one member there, which the put(@NotNull Integer) of a Java subclass implements
abstract class CharSequenceHiddenGenericPutJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerGenericPutClass(), GenericCharSequencePut<Int>, HiddenGenericPut<Int>

abstract class NotNullBoxedJavaPutBelowCharSequenceHiddenJoinImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutBelowCharSequenceHiddenJoin()

class NotNullBoxedJavaPutBelowCharSequenceHiddenJoinConcrete : NotNullBoxedJavaPutBelowCharSequenceHiddenJoinImpl()

// the same next to GenericPut<@NotNull Integer> too, which makes the put(Integer) take Int
abstract class BoxedJavaPutOverHiddenOpenGenericPutAndNotNullIntegerPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenOpenGenericPutAndNotNullIntegerPut()

abstract class HiddenOpenGenericPut<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    open fun put(t: T): String = ""
}

// the put(@NotNull Integer) of the Java class overrides the hidden put(t: T) of HiddenOpenGenericPut<Integer>,
// and the put(t: T) of GenericPut<@Nullable Integer>, visible then, taking Int!, as the nullabilities disagree
abstract class NotNullBoxedJavaPutOverHiddenOpenAndNullableGenericPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaNotNullBoxedPutOverHiddenOpenAndNullableGenericPut()

class NotNullBoxedJavaPutOverHiddenOpenAndNullableGenericPutConcrete : NotNullBoxedJavaPutOverHiddenOpenAndNullableGenericPutImpl()

fun NotNullBoxedJavaPutOverHiddenOpenAndNullableGenericPutImpl.putNull(): String = put(t = null)

abstract class HiddenAbstractGenericPut<T> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    abstract fun put(t: T): String
}

// the put(Integer) of the Java class implements the hidden put(t: T) of HiddenAbstractGenericPut<Integer>,
// and the one of GenericPut<@NotNull Integer>, which the Kotlin class merges with the put(t: T) of GenericDefaultPut<Int>
abstract class BoxedJavaPutOverHiddenAbstractAndNotNullGenericPutDefaultJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenAbstractAndNotNullGenericPut(), GenericDefaultPut<Int>

fun BoxedJavaPutOverHiddenAbstractAndNotNullGenericPutDefaultJoin.putNamed(): String = put(t = 1)

// the put(Integer) of the Java class, taking Int!, a JVM method of its own next to the put(t: T) of GenericDefaultPut<Int>,
// put(Object), two members, which a concrete subclass cannot join, "inherited platform declarations clash"
abstract class BoxedJavaPutOverHiddenOpenRenamedAndNullableGenericPutDefaultJoin :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenOpenRenamedAndNullableGenericPut(), GenericDefaultPut<Int>

fun BoxedJavaPutOverHiddenOpenRenamedAndNullableGenericPutDefaultJoin.putNull(): String = put(null)

// one member implemented by the put(Integer) of the Java class, next to a hidden one
abstract class BoxedJavaPutOverHiddenNullableAndRenamedGenericPutImpl :
    com.xemantic.kotlin.introspection.test.other.JavaBoxedPutOverHiddenNullableAndRenamedGenericPut()

class BoxedJavaPutOverHiddenNullableAndRenamedGenericPutConcrete : BoxedJavaPutOverHiddenNullableAndRenamedGenericPutImpl()

fun BoxedJavaPutOverHiddenNullableAndRenamedGenericPutImpl.putNull(): String = put(null)

// the computeIfAbsent of java.util.HashMap keeps the enhancement of the one of java.util.Map, so that join.computeIfAbsent(…) compiles,
// while the one of a Java override does not, losing to the hidden member, so that javaJoin.computeIfAbsent(…) does not,
// nor the one of java.util.HashMap inherited through a Java class not declaring it again
interface HiddenMergedComputeIfAbsent : MutableMap<String, String> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun computeIfAbsent(key: String, mappingFunction: java.util.function.Function<in String, out String>): String
}

abstract class HiddenMergedComputeIfAbsentJoin : java.util.HashMap<String, String>(), HiddenMergedComputeIfAbsent

abstract class HiddenMergedJavaComputeIfAbsentJoin :
    com.xemantic.kotlin.introspection.test.other.JavaComputingMap<String, String>(), HiddenMergedComputeIfAbsent

abstract class HiddenMergedJavaInheritedComputeIfAbsentJoin :
    com.xemantic.kotlin.introspection.test.other.JavaInheritingMap<String, String>(), HiddenMergedComputeIfAbsent

interface HiddenMergedFunction : java.util.function.Function<String, String> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun apply(t: String): String
}

abstract class HiddenMergedJavaFunctionJoin :
    com.xemantic.kotlin.introspection.test.other.JavaHiddenMergedFunction, HiddenMergedFunction

abstract class HiddenMergedJavaFunctionJoinReversed :
    HiddenMergedFunction, com.xemantic.kotlin.introspection.test.other.JavaHiddenMergedFunction

interface HiddenMergedFunctionOverload : com.xemantic.kotlin.introspection.test.other.JavaHiddenMergedFunctionOverload {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun apply(s: CharSequence): String
}

abstract class HiddenMergedJavaFunctionOverloadJoin :
    com.xemantic.kotlin.introspection.test.other.JavaHiddenMergedFunctionOverload, HiddenMergedFunctionOverload

// the visible member of the first direct supertype is still picked when the hidden one of the second overrides
// a visible override of it in turn, which stands for it only on the second supertype, so that join.f() compiles,
// also through a superclass, and the run() of Runnable next to a superclass of java.lang.Thread,
// while kotlinc 2.4 rejects reversed.f(), unchecked by the build
interface HiddenMergedMid : HiddenMergedRoot {
    override fun f(): Int
}

interface HiddenMergedMidLeft : HiddenMergedMid {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun f(): Int
}

interface HiddenMergedMidJoin : HiddenMergedRoot, HiddenMergedMidLeft

interface HiddenMergedMidJoinReversed : HiddenMergedMidLeft, HiddenMergedRoot

abstract class HiddenMergedMidClass : HiddenMergedRoot {
    override fun f(): Int = 1
}

abstract class HiddenMergedMidLeftClass : HiddenMergedMidClass() {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun f(): Int = 2
}

abstract class HiddenMergedMidClassJoin : HiddenMergedRoot, HiddenMergedMidLeftClass()

abstract class HiddenMergedHiddenRunThread : Thread() {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun run() {}
}

abstract class HiddenMergedHiddenRunThreadJoin : Runnable, HiddenMergedHiddenRunThread()

abstract class HiddenMergedFinalRunThread : Thread() {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    final override fun run() {}
}

abstract class HiddenMergedFinalRunThreadJoin : Runnable, HiddenMergedFinalRunThread()

abstract class HiddenGenericPutImplementation : GenericPut<Int> {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun put(t: Int): String = ""
}

abstract class HiddenGenericPutImplementationJoin : PrimitivePut, HiddenGenericPutImplementation()

abstract class HiddenPrimitiveJavaPutOverride : com.xemantic.kotlin.introspection.test.other.JavaPrimitivePut() {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun put(key: Int): String = ""
}

abstract class HiddenPrimitiveJavaPutOverrideJoin : GenericPut<Int>, HiddenPrimitiveJavaPutOverride()

interface HiddenImplementedTaker {
    fun take(a: String): String
}

interface HiddenImplementedOtherTaker {
    fun take(b: String): String
}

abstract class HiddenTakerImplementation : HiddenImplementedTaker {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    override fun take(h: String): String = ""
}

// the hidden take(h: String) declared abstract again by the Java subclass implements nothing,
abstract class HiddenReabstractedTakerJoin :
    HiddenImplementedOtherTaker, com.xemantic.kotlin.introspection.test.other.JavaReabstractedHiddenTaker()

// and so does a Java subclass implementing it again
abstract class HiddenReimplementedTakerJoin :
    HiddenImplementedOtherTaker, com.xemantic.kotlin.introspection.test.other.JavaReimplementedHiddenTaker()

interface HiddenStringPut {
    @Deprecated("replaced", level = DeprecationLevel.HIDDEN)
    fun put(s: String): String = ""
}

// the hidden put(s: String) is an overload of its own, so that the put(t: T) of GenericPutImplementation, contributed first,
// is picked like without it
abstract class HiddenOverloadGenericPutImplementationJoin :
    com.xemantic.kotlin.introspection.test.other.JavaIntegerGenericPutImplementation(), PrimitivePut, HiddenStringPut

// compile, as the hidden members of the superclasses implement the merged members the compiler picks, though not listed
@Suppress("unused")
private class HiddenMergedImplementations {
    class MidClassJoin : HiddenMergedMidClassJoin()
    class RunThreadJoin : HiddenMergedHiddenRunThreadJoin()
    class FinalRunThreadJoin : HiddenMergedFinalRunThreadJoin()
    class GenericPutImplementationJoin : HiddenGenericPutImplementationJoin()
    class PrimitiveJavaPutOverrideJoin : HiddenPrimitiveJavaPutOverrideJoin()
}

// compiles, as the merged members picked are not hidden
@Suppress("unused")
private fun callMergedMembers(
    overriddenJoin: HiddenMergedOverriddenJoin,
    overriddenViaSub: HiddenMergedOverriddenViaSub,
    overriddenClassJoin: HiddenMergedOverriddenClassJoin,
    restored: HiddenMergedInternalRestoredSub,
    @Suppress("DEPRECATION_ERROR") restoredClass: HiddenMergedHiddenRestoredClassSub,
    restoredLeft: HiddenMergedInternalRestoredLeftSub,
    runOverrideJoin: HiddenMergedRunOverrideJoin,
    supplierJoin: HiddenMergedSupplierJoin,
    runJoin: HiddenMergedRunJoin,
    runThread: HiddenMergedRunThread,
    joinReversed: HiddenMergedJoinReversed,
    restoredSubReversed: HiddenMergedJoinRestoredSubReversed,
    specific: HiddenMergedSpecificJoin,
    specificReversed: HiddenMergedSpecificJoinReversed,
    genericClassReversed: HiddenMergedGenericClassJoinReversed,
    arguments: HiddenMergedArguments,
    extended: HiddenMergedExtended,
    pinned: HiddenMergedPinned,
    midJoin: HiddenMergedMidJoin,
    midClassJoin: HiddenMergedMidClassJoin,
    hiddenRunThreadJoin: HiddenMergedHiddenRunThreadJoin,
    internalThread: HiddenMergedInternalThreadSub,
    nullableArgumentCallJoin: HiddenMergedNullableArgumentCallJoin,
    anyOverride: HiddenAnyOverride,
    anyOverrideSub: HiddenAnyOverrideSub,
    valueToString: HiddenAnyOverrideValue,
    implemented: HiddenMergedInternalImplementedSub,
    finalOverride: HiddenMergedInternalFinalOverrideSub,
    finalGet: HiddenMergedInternalFinalGetSub,
    finalThreadOverride: HiddenMergedInternalFinalThreadOverrideSub,
    defaultRun: HiddenMergedInternalDefaultRunSub,
    defaultSupplier: HiddenMergedInternalDefaultSupplierSub,
    computeIfAbsentJoin: HiddenMergedComputeIfAbsentJoin,
    inheritedDirectSupplierJoin: HiddenMergedJavaInheritedDirectSupplierJoin
) {
    overriddenJoin.f()
    overriddenViaSub.f()
    overriddenClassJoin.f()
    restored.f()
    restoredClass.f()
    restoredLeft.f()
    runOverrideJoin.run()
    supplierJoin.get()
    runJoin.run()
    runThread.run()
    joinReversed.f()
    restoredSubReversed.f()
    specific.h()
    specificReversed.h()
    genericClassReversed.o("")
    arguments.f(1)
    extended.f().length
    pinned.member().length
    midJoin.f()
    midClassJoin.f()
    hiddenRunThreadJoin.run()
    internalThread.run()
    nullableArgumentCallJoin.call()
    anyOverride.toString()
    anyOverrideSub.toString()
    valueToString.toString()
    implemented.f()
    finalOverride.f()
    finalGet[0]
    finalThreadOverride.run()
    defaultRun.run()
    defaultSupplier.get()
    computeIfAbsentJoin.computeIfAbsent("") { it }
    inheritedDirectSupplierJoin.get()
}

// compiles, as the suspend invoke picked is not hidden
@Suppress("unused")
private suspend fun callMergedSuspendInvoke(join: HiddenMergedSuspendInvokeJoin) {
    join(1)
}

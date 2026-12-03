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

package com.xemantic.kotlin.introspection.othermodule

// The internal members are overridable only within this module
open class InternalBase {
    internal open fun reset() {}
    internal open val state: Int get() = 0
    open fun keep() {}
    // its JVM method cannot be resolved without the marker class, left out by a test
    internal open fun mark(marker: OtherModuleMarker) {}
}

class SameModuleSubclass : InternalBase() {
    override fun reset() {}
    public override val state: Int get() = 1
}

// A @PublishedApi internal member is not mangled, unlike other internal members
open class PublishedApiBase {
    @PublishedApi
    internal open fun publish() {}
}

// An internal member overloaded by a public one
open class OverloadedInternalBase {
    internal open fun reset() {}
    open fun reset(force: Boolean) {}
}

// An internal member declaring a default value, which its overrides inherit
open class InternalDefaultsBase {
    internal open fun find(limit: Int = 10) {}
}

// Left out of the class loader of a test, so that the classes referring to it cannot be reflected
class OtherModuleMarker

// An internal abstract member, which no subclass of another module can implement, as kotlinc rejects an override there,
// while it compiles a public member of its signature, which does not override it (#390)
abstract class InternalAbstractBase {
    internal abstract fun ia(): String
}

// An internal member of a type parameter, which the compiler merges with a public member of its signature
// in a subclass of another module, counting its parameter name for the ones a call may name
abstract class InternalGenericPut<T> {
    internal open fun put(i: T): String = ""
}

// An internal member overridden by a public one of another parameter name, which a subclass of another module inherits
// along a single path, so that a call names it by the name of the public one
abstract class InternalIntPut {
    internal open fun put(i: Int): String = ""
}

@Suppress("PARAMETER_NAME_CHANGED_ON_OVERRIDE")
abstract class RenamingInternalIntPut : InternalIntPut() {
    public override fun put(x: Int): String = ""
}

class UnreflectableSameModuleSubclass : InternalBase() {
    public override val state: Int get() = 1
    public override fun mark(marker: OtherModuleMarker) {}
    fun take(marker: OtherModuleMarker) {}
}

open class UnreflectableOpenSameModuleSubclass : InternalBase() {
    public override val state: Int get() = 1
    public override fun mark(marker: OtherModuleMarker) {}
    fun take(marker: OtherModuleMarker) {}
}

// An internal interface given its type argument by Java interfaces, reached along two paths by a subclass in another module (#431)
internal interface InternalTypedAcceptor<T> {
    fun go(a: T)
}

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

// the original, next to which tests put a copy of another version of it, see CopiedOtherVersion
interface Copied {
    fun first()
    fun fourth()
}

// another version of Copied, which tests copy, like relocated alone, to a package of its own, its metadata naming it Copied
interface CopiedOtherVersion {
    fun first()
    fun third()
}

interface CopiedKotlinMid : Copied

// implementing the copy through the Java interface, and the original through the Kotlin one, reached after the copy
abstract class CopiedThroughKotlinMid : CopiedJavaMid, CopiedKotlinMid

// the original of a subtype of Copied, next to which tests put a copy of another version, see CopiedChildOtherVersion
interface CopiedChild : Copied {
    fun child()
}

// another version of CopiedChild, which tests copy alone, so that the copy still extends the original Copied
interface CopiedChildOtherVersion : Copied {
    fun otherChild()
}

abstract class CopiedChildOwner : CopiedChildJavaMid

// the originals of the classes of copyv2, which tests copy next to them
interface CopiedParent {
    fun first()
}

interface CopiedLeaf : CopiedParent {
    fun leaf()
}

abstract class CopiedLeafOwner : CopiedLeafJavaMid {
    override fun first() {}
}

// implementing the copy of CopiedParent through the Java interface, next to the original
abstract class CopiedParentOwner : CopiedParentJavaMid, CopiedParent

class CopiedEvent

// a generic original, next to which tests put a copy of another version of it, see CopiedGenericOtherVersion
interface CopiedGeneric<T> {
    fun gfirst(t: T)
    fun gfourth()
}

// another version of CopiedGeneric, which tests copy, its metadata naming it CopiedGeneric
interface CopiedGenericOtherVersion<T> {
    fun gfirst(t: T)
    fun gthird()
}

interface CopiedGenericKotlinMid : CopiedGeneric<CopiedEvent>

// implementing the copy through the Java interface first, giving the platform type CopiedEvent!, see CopiedGenericJavaMid
abstract class CopiedGenericThroughJavaFirst : CopiedGenericJavaMid, CopiedGenericKotlinMid

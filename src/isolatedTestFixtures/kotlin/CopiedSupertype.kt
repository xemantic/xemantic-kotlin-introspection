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

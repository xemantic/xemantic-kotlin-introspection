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

// iterators whose hasNext is only an operator extension of this module, internal or private, see #460:
// kotlinc 2.4.21 compiles a for loop of another module through both, passing over their visibility,
// which runs through the internal one, a public JVM method, but fails through the private one with NoSuchMethodError
class InternalHasNextIterator {
    operator fun next(): Int = 0
}

internal operator fun InternalHasNextIterator.hasNext(): Boolean = false

class PrivateHasNextIterator {
    operator fun next(): Int = 0
}

@Suppress("unused")
private operator fun PrivateHasNextIterator.hasNext(): Boolean = false

// iterators whose hasNext or next is only an internal function of this module, a member, or an extension which is no operator,
// which kotlinc 2.4.21 calls from a for loop of another module, as the only candidate of its name, see #460
class InternalMemberHasNextIterator {
    internal fun hasNext(): Boolean = false
    operator fun next(): Int = 0
}

class InternalNonOperatorNextIterator {
    operator fun hasNext(): Boolean = false
}

internal fun InternalNonOperatorNextIterator.next(): Int = 0

// iterators whose internal operator extension hasNext kotlinc does not call from a for loop of another module, see #460:
// next to a public member which is no operator, which it calls instead, failing to compile,
// next to another internal one, as none of the two is applicable, or deprecated as hidden
class NonOperatorHasNextIterator {
    fun hasNext(): Boolean = false
    operator fun next(): Int = 0
}

internal operator fun NonOperatorHasNextIterator.hasNext(): Boolean = false

class TwoInternalHasNextIterator {
    internal fun hasNext(): Boolean = false
    operator fun next(): Int = 0
}

@Suppress("EXTENSION_SHADOWED_BY_MEMBER")
internal operator fun TwoInternalHasNextIterator.hasNext(): Boolean = false

class HiddenInternalHasNextIterator {
    operator fun next(): Int = 0
}

@Deprecated("Hidden", level = DeprecationLevel.HIDDEN)
internal operator fun HiddenInternalHasNextIterator.hasNext(): Boolean = false

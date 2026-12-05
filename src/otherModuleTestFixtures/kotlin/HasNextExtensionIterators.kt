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

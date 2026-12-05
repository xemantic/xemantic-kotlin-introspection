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

// Tests leave the class file of AbsentIteratorBase out of the class loader,
// so that the operators hasNext and next of the iterator returned by the operator extension iterator cannot be seen, see #460
open class AbsentIteratorBase {
    operator fun hasNext(): Boolean = false
    operator fun next(): Int = 0
}

class AbsentBaseIterator : AbsentIteratorBase()

interface AbsentBaseIteratorCompanionSupertype

class AbsentBaseIteratorCompanionHolder {
    companion object : AbsentBaseIteratorCompanionSupertype {
        fun iterator(): Int = 0
    }
}

operator fun AbsentBaseIteratorCompanionSupertype.iterator(): AbsentBaseIterator = AbsentBaseIterator()

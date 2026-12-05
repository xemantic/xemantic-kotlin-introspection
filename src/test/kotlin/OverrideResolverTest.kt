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

package com.xemantic.kotlin.introspection

import com.xemantic.kotlin.introspection.test.other.PackagePrivateBase
import com.xemantic.kotlin.test.assert
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.metadata.ClassKind
import kotlin.metadata.KmClass
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmFunction
import kotlin.metadata.KmType
import kotlin.metadata.KmTypeParameter
import kotlin.metadata.KmTypeProjection
import kotlin.metadata.KmValueParameter
import kotlin.metadata.KmVariance
import kotlin.metadata.Modality
import kotlin.metadata.Visibility
import kotlin.metadata.declaresDefaultValue
import kotlin.metadata.isInner
import kotlin.metadata.isNullable
import kotlin.metadata.isSuspend
import kotlin.metadata.kind
import kotlin.metadata.modality
import kotlin.metadata.jvm.JvmMethodSignature
import kotlin.metadata.jvm.KotlinClassMetadata
import kotlin.metadata.jvm.signature
import kotlin.metadata.visibility
import kotlin.test.Test
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type

class OverrideResolverTest {

    private fun type(name: String) = KmType().apply { classifier = KmClassifier.Class(name) }

    private fun function(name: String) = KmFunction(name).apply {
        visibility = Visibility.PUBLIC
        modality = Modality.OPEN
        returnType = type("kotlin/Unit")
    }

    private fun kmClass(name: String, supertype: String? = null, vararg functions: String) = KmClass().apply {
        this.name = name
        visibility = Visibility.PUBLIC
        modality = Modality.OPEN
        supertype?.let { supertypes += type(it) }
        functions.forEach { this.functions += function(it) }
    }

    /**
     * @param classFiles the class files served by their Kotlin class names, like `test/Owner`.
     * @param unloadableClassFiles the class files of the classes which cannot be loaded, by their Kotlin class names.
     * @param readClassFile reads the class file of a class by its Kotlin class name, like from the [classFiles].
     */
    private fun overrideResolver(
        builtinClasses: Map<String, KmClass> = emptyMap(),
        classes: Map<String, KmClass> = emptyMap(),
        classFiles: Map<String, ByteArray> = emptyMap(),
        unloadableClassFiles: Map<String, ByteArray> = emptyMap(),
        transientFailures: TransientFailures = TransientFailures(),
        classLoader: ClassLoader = javaClass.classLoader,
        loadClass: (String) -> Class<*>? = { null },
        readClassFile: (String) -> ByteArray? = { classFiles[it] },
        loadKmClass: (String) -> KmClass? = { classes[it] }
    ) = OverrideResolver(
        classLoader = classLoader,
        loadClassByMetadataName = loadClass,
        loadKmClassByMetadataName = loadKmClass,
        readClassBytesByMetadataName = readClassFile,
        unloadableClassBytesByMetadataName = { unloadableClassFiles[it] },
        transientFailures = transientFailures,
        builtinClasses = { builtinClasses },
        builtinTypes = emptyMap()
    )

    @Test
    fun `should tell overrides of built-in declaration and class file declaration of the same name apart`() {
        // given
        // like the incomplete .kotlin_builtins declaration of a built-in type having its own class file
        val builtinOwner = kmClass("test/Owner", supertype = "test/BuiltinBase")
        val classFileOwner = kmClass("test/Owner", supertype = "test/ClassFileBase")
        val resolver = overrideResolver(
            builtinClasses = mapOf("test/Owner" to builtinOwner),
            classes = mapOf(
                "test/BuiltinBase" to kmClass("test/BuiltinBase", null, "fromBuiltin"),
                "test/ClassFileBase" to kmClass("test/ClassFileBase", null, "fromClassFile")
            )
        )

        // when
        val builtinOverrides = listOf(
            resolver.isOverride(OverrideResolver.Owner(builtinOwner), function("fromBuiltin")),
            resolver.isOverride(OverrideResolver.Owner(builtinOwner), function("fromClassFile"))
        )
        val classFileOverrides = listOf(
            resolver.isOverride(OverrideResolver.Owner(classFileOwner), function("fromBuiltin")),
            resolver.isOverride(OverrideResolver.Owner(classFileOwner), function("fromClassFile"))
        )

        // then
        assert(builtinOverrides == listOf(true, false))
        assert(classFileOverrides == listOf(false, true))
    }

    /**
     * Like `put(key: Int)`, of the [descriptor], or of the nullable `Int?`, when [isNullable].
     */
    private fun intFunction(descriptor: String?, isNullable: Boolean = false) = function("put").apply {
        valueParameters += KmValueParameter("key").apply { type = type("kotlin/Int").apply { this.isNullable = isNullable } }
        signature = descriptor?.let { JvmMethodSignature("put", it) }
    }

    @Test
    fun `should tell overrides of Java method by its primitive types regardless of nullability`() {
        // given
        // like a Java class implementing `interface PrimitivePut { fun put(key: Int) }` of put(int), and declaring put(Integer)
        val owner = kmClass("test/JavaPut", supertype = "test/PrimitivePut")
        val resolver = overrideResolver(
            classes = mapOf("test/PrimitivePut" to kmClass("test/PrimitivePut").apply { functions += intFunction("(I)V") })
        )

        // when
        val primitive = resolver.overriddenMembers(OverrideResolver.Owner(owner), intFunction(null), jvmDescriptor = "(I)V")
        // the Int? of the platform type Int!, as kotlin-reflect describes it
        val boxed = resolver.overriddenMembers(
            OverrideResolver.Owner(owner), intFunction(null, isNullable = true), jvmDescriptor = "(Ljava/lang/Integer;)V"
        )
        val boxedByKotlinTypes = resolver.overriddenMembers(OverrideResolver.Owner(owner), intFunction(null))

        // then
        assert(primitive == setOf("test/PrimitivePut#context() fun put(kotlin/Int)"))
        assert(boxed.isEmpty())
        assert(boxedByKotlinTypes == primitive)
    }

    /**
     * Like `fun <T> sort(x: T) where T : …`, of the type parameter of the [id], bounded by the [bounds].
     */
    private fun boundedFunction(id: Int, vararg bounds: KmType) = function("sort").apply {
        typeParameters += KmTypeParameter("T", id, KmVariance.INVARIANT).apply { upperBounds += bounds }
        valueParameters += KmValueParameter("x").apply { type = KmType().apply { classifier = KmClassifier.TypeParameter(id) } }
    }

    @Test
    fun `should tell override of generic function by bounds of its type parameters in any order`() {
        // given
        // like `open class Base { open fun <T> sort(x: T) where T : CharSequence, T : Comparable<T> }`
        fun comparable(id: Int) = type("kotlin/Comparable").apply {
            arguments += KmTypeProjection(KmVariance.INVARIANT, KmType().apply { classifier = KmClassifier.TypeParameter(id) })
        }
        val base = kmClass("test/Base").apply { functions += boundedFunction(0, type("kotlin/CharSequence"), comparable(0)) }
        // like `class Owner<X : CharSequence> : Base()`
        val owner = kmClass("test/Owner", supertype = "test/Base").apply {
            typeParameters += KmTypeParameter("X", 0, KmVariance.INVARIANT).apply { upperBounds += type("kotlin/CharSequence") }
        }
        val resolver = overrideResolver(classes = mapOf("test/Base" to base))

        // when
        val reordered = resolver.isOverride(OverrideResolver.Owner(owner), boundedFunction(1, comparable(1), type("kotlin/CharSequence")))
        val otherBound = resolver.isOverride(OverrideResolver.Owner(owner), boundedFunction(1, type("kotlin/CharSequence")))
        val oneMoreBound = resolver.isOverride(
            OverrideResolver.Owner(owner), boundedFunction(1, type("kotlin/CharSequence"), comparable(1), type("kotlin/Any"))
        )
        val classTypeParameterBound = resolver.isOverride(
            OverrideResolver.Owner(owner), boundedFunction(1, KmType().apply { classifier = KmClassifier.TypeParameter(0) })
        )

        // then
        assert(reordered)
        assert(!otherBound)
        assert(!oneMoreBound)
        assert(!classTypeParameterBound)
    }

    /**
     * A function taking a value of the type parameter of the [id], like `accept(value: T)`.
     */
    private fun typeParameterFunction(name: String, id: Int) = function(name).apply {
        valueParameters += KmValueParameter("value").apply {
            type = KmType().apply { classifier = KmClassifier.TypeParameter(id) }
        }
    }

    /**
     * Like `abstract class Base<T> { abstract fun accept(value: T) }`.
     */
    private fun genericBase(name: String) = kmClass(name).apply {
        typeParameters += KmTypeParameter("T", 0, KmVariance.INVARIANT)
        functions += typeParameterFunction("accept", 0)
    }

    @Test
    fun `should find supertypes of relocated owner in its package by their located names`() {
        // given
        // like by shading, relocating the binary names of the classes, but not their names in the Kotlin metadata
        val owner = kmClass("test/Owner", supertype = "test/Base")
        val resolver = overrideResolver(
            classes = mapOf(
                "test/Base" to kmClass("test/Base", null, "original"),
                "shaded/test/Base" to kmClass("test/Base", null, "relocated")
            )
        )
        val original = OverrideResolver.Owner(owner, "test/Owner")
        val relocated = OverrideResolver.Owner(owner, "shaded/test/Owner")

        // when
        val originalOverrides = listOf(
            resolver.isOverride(original, function("original")),
            resolver.isOverride(original, function("relocated"))
        )
        val relocatedOverrides = listOf(
            resolver.isOverride(relocated, function("original")),
            resolver.isOverride(relocated, function("relocated"))
        )

        // then
        assert(originalOverrides == listOf(true, false))
        assert(relocatedOverrides == listOf(false, true))
    }

    @Test
    fun `should find supertypes of other packages relocated with the owner by the prefix of its relocation`() {
        // given
        // like relocated by shading, prepending shaded/ to all the packages
        val owner = kmClass("test/Owner", supertype = "other/Base")
        val resolver = overrideResolver(
            classes = mapOf(
                "other/Base" to kmClass("other/Base", null, "original"),
                "shaded/other/Base" to kmClass("other/Base", null, "relocated")
            )
        )
        val relocated = OverrideResolver.Owner(owner, "shaded/test/Owner")

        // when
        val overrides = listOf(
            resolver.isOverride(relocated, function("original")),
            resolver.isOverride(relocated, function("relocated"))
        )

        // then
        assert(overrides == listOf(false, true))
    }

    @Test
    fun `should find supertypes of relocated owner which are not relocated by their metadata names`() {
        // given
        // like a class excluded from the relocation, of another package, or of the same one
        val owner = kmClass("test/Owner", supertype = "other/Base").apply { supertypes += type("test/SamePackageBase") }
        val resolver = overrideResolver(
            classes = mapOf(
                "other/Base" to kmClass("other/Base", null, "fromOtherPackage"),
                "test/SamePackageBase" to kmClass("test/SamePackageBase", null, "fromSamePackage")
            )
        )
        val relocated = OverrideResolver.Owner(owner, "shaded/test/Owner")

        // when
        val overrides = listOf(
            resolver.isOverride(relocated, function("fromOtherPackage")),
            resolver.isOverride(relocated, function("fromSamePackage"))
        )

        // then
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should find supertypes of subpackage of renamed package of relocated owner by their located names`() {
        // given
        // like relocated by shading from test/ to renamed/, with the subpackages
        val owner = kmClass("test/Owner", supertype = "test/sub/Base")
        val resolver = overrideResolver(
            classes = mapOf(
                "test/sub/Base" to kmClass("test/sub/Base", null, "original"),
                "renamed/sub/Base" to kmClass("test/sub/Base", null, "relocated")
            )
        )
        val relocated = OverrideResolver.Owner(owner, "renamed/Owner")

        // when
        val overrides = listOf(
            resolver.isOverride(relocated, function("original")),
            resolver.isOverride(relocated, function("relocated"))
        )

        // then
        assert(overrides == listOf(false, true))
    }

    @Test
    fun `should find supertypes of owner relocated to the root package by their located names`() {
        // given
        // like relocated by shading from test/ to the root package
        val owner = kmClass("test/Owner", supertype = "test/Base")
        val resolver = overrideResolver(
            classes = mapOf(
                "test/Base" to kmClass("test/Base", null, "original"),
                "Base" to kmClass("test/Base", null, "relocated")
            )
        )
        val relocated = OverrideResolver.Owner(owner, "Owner")

        // when
        val overrides = listOf(
            resolver.isOverride(relocated, function("original")),
            resolver.isOverride(relocated, function("relocated"))
        )

        // then
        assert(overrides == listOf(false, true))
    }

    @Test
    fun `should not take overload for override of Java supertype of subpackage of owner relocated to the root package`() {
        // given
        // like relocated by shading from test/ to the root package, and test/sub/ to sub/
        val owner = kmClass("test/Owner", supertype = "test/sub/Listener").apply {
            functions += functionTaking("on", "test/sub/Event")
            functions += functionTaking("on", "test/sub/Other")
        }
        val listener = ClassWriter(0).apply {
            visit(
                Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT or Opcodes.ACC_INTERFACE,
                "sub/Listener", null, "java/lang/Object", null
            )
            visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, "on", "(Lsub/Event;)V", null, null)
            visitEnd()
        }.toByteArray()
        val ownerClassFile = ClassWriter(0).apply {
            visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "Owner", null, "java/lang/Object", arrayOf("sub/Listener"))
            visitMethod(Opcodes.ACC_PUBLIC, "on", "(Lsub/Event;)V", null, null)
            visitMethod(Opcodes.ACC_PUBLIC, "on", "(Lsub/Other;)V", null, null)
            visitEnd()
        }.toByteArray()
        val resolver = overrideResolver(
            classFiles = mapOf("Owner" to ownerClassFile),
            unloadableClassFiles = mapOf("sub/Listener" to listener)
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "Owner"), it) }

        // then
        // the class file tells test/sub/ relocated to sub/, translated back, so that the JVM method of the overload,
        // taking sub/Other, is not taken for a shrunk one, as when the root package relocated its subpackages
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should translate names of classes relocated to the root package both ways`() {
        // given
        val relocation = checkNotNull(Relocation.of("test/Owner", "Owner"))

        // when
        val located = listOf(relocation.located("test/Base"), relocation.located("test/sub/Base"), relocation.located("other/Base"))
        val unlocated = listOf(relocation.unlocated("Base"), relocation.unlocated("sub/Base"), relocation.unlocated("other/Base"))
        val descriptor = relocation.unlocatedDescriptor("on(LEvent;Lother/Event;)V")

        // then
        // only the classes of the package itself are relocated, to and from the root package,
        // as the root package, containing every other one, tells no subpackage apart
        assert(located == listOf("Base", null, null))
        assert(unlocated == listOf("test/Base", "sub/Base", "other/Base"))
        assert(descriptor == "on(Ltest/Event;Lother/Event;)V")
    }

    /**
     * The class file of a class of the [internalName], like `test/Owner`, implementing the [interfaces],
     * telling the JVM names of its supertypes, which shading rewrites, unlike the Kotlin metadata.
     */
    private fun classFile(internalName: String, vararg interfaces: String): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, internalName, null, "java/lang/Object", arrayOf(*interfaces)
        )
        writer.visitEnd()
        return writer.toByteArray()
    }

    @Test
    fun `should find relocated supertypes of owner which is not relocated by the names its class file refers to`() {
        // given
        // like an app shading its dependencies, rewriting its own class files, but not their Kotlin metadata
        val owner = kmClass("app/Owner", supertype = "lib/Base")
        val resolver = overrideResolver(
            classes = mapOf(
                "lib/Base" to kmClass("lib/Base", null, "original"),
                "app/shaded/lib/Base" to kmClass("lib/Base", null, "relocated")
            ),
            classFiles = mapOf("app/Owner" to classFile("app/Owner", "app/shaded/lib/Base"))
        )

        // when
        val overrides = listOf(
            resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
            resolver.isOverride(OverrideResolver.Owner(owner), function("relocated"))
        )

        // then
        assert(overrides == listOf(false, true))
    }

    @Test
    fun `should find relocated supertypes of owner by the names its class file too new to be parsed refers to`() {
        // given
        // like above, the class file of the owner of a version ASM cannot parse
        val owner = kmClass("app/Owner", supertype = "lib/Base")
        val resolver = overrideResolver(
            classes = mapOf(
                "lib/Base" to kmClass("lib/Base", null, "original"),
                "app/shaded/lib/Base" to kmClass("lib/Base", null, "relocated")
            ),
            classFiles = mapOf("app/Owner" to tooNew(classFile("app/Owner", "app/shaded/lib/Base")))
        )

        // when
        val overrides = listOf(
            resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
            resolver.isOverride(OverrideResolver.Owner(owner), function("relocated"))
        )

        // then
        assert(overrides == listOf(false, true))
    }

    /**
     * A function taking a value of the class of the [typeName], like `on(event: lib/Event)`,
     * with its JVM signature, which shading does not rewrite in the metadata.
     */
    private fun functionTaking(name: String, vararg typeNames: String) = function(name).apply {
        typeNames.forEachIndexed { index, typeName ->
            valueParameters += KmValueParameter("value$index").apply { type = type(typeName) }
        }
        signature = JvmMethodSignature(name, typeNames.joinToString("", "(", ")V") { "L$it;" })
    }

    @Test
    fun `should match parameter types of other relocated package of owner which is not relocated by its JVM methods`() {
        // given
        // like an app shading its dependencies, the Java interface lib/Listener taking lib2/Event, and lib2 itself
        val owner = kmClass("app/Owner", supertype = "lib/Listener").apply {
            functions += functionTaking("on", "lib2/Event")
            functions += functionTaking("on", "lib2/Other")
        }
        val listener = ClassWriter(0).apply {
            visit(
                Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT or Opcodes.ACC_INTERFACE,
                "app/shaded/lib/Listener", null, "java/lang/Object", null
            )
            visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, "on", "(Lapp/shaded/lib2/Event;)V", null, null)
            visitEnd()
        }.toByteArray()
        val ownerClassFile = ClassWriter(0).apply {
            visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "app/Owner", null, "java/lang/Object", arrayOf("app/shaded/lib/Listener"))
            visitMethod(Opcodes.ACC_PUBLIC, "on", "(Lapp/shaded/lib2/Event;)V", null, null)
            visitMethod(Opcodes.ACC_PUBLIC, "on", "(Lapp/shaded/lib2/Other;)V", null, null)
            visitEnd()
        }.toByteArray()
        val resolver = overrideResolver(
            classFiles = mapOf("app/Owner" to ownerClassFile),
            unloadableClassFiles = mapOf("app/shaded/lib/Listener" to listener)
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM method of the overload, taking the relocated type, is not taken for a shrunk one
        assert(overrides == listOf(true, false))
    }

    /**
     * The class file of a class of the [internalName], like `app/Owner`, extending the [superName], implementing the [interfaces],
     * and declaring the [methods], names followed by descriptors, like `on(Lapp/shaded/lib/Event;)V`,
     * or of a Java interface, if it [isInterface], telling the JVM names, which shading rewrites, unlike the Kotlin metadata,
     * and the [staticMethods], like the ones of the `@JvmStatic` functions of a companion object,
     * of the [staticAccess], like `ACC_SYNTHETIC` of the one of a default argument, or `ACC_PRIVATE` of the body of a lambda.
     *
     * @param signature the generic signature of the class, written as it is, also when malformed.
     * @param methodSignatures the generic signatures of the [methods], by the methods.
     * @param isAnnotated whether the class is annotated with `lib/Marker`, of the single element `count`,
     *   the `RuntimeVisibleAnnotations` attribute being the only one of the class then, ending the class file,
     *   see [withAnnotationsAttribute].
     */
    private fun classFile(
        internalName: String,
        methods: List<String>,
        superName: String = "java/lang/Object",
        interfaces: List<String> = emptyList(),
        isInterface: Boolean = false,
        isAnnotated: Boolean = false,
        staticMethods: List<String> = emptyList(),
        staticAccess: Int = Opcodes.ACC_PUBLIC,
        signature: String? = null,
        methodSignatures: Map<String, String> = emptyMap()
    ): ByteArray = ClassWriter(0).apply {
        val access = if (isInterface) Opcodes.ACC_ABSTRACT or Opcodes.ACC_INTERFACE else 0
        visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or access, internalName, signature, superName, interfaces.toTypedArray())
        if (isAnnotated) {
            visitAnnotation("Llib/Marker;", true).apply {
                visit("count", 1)
                visitEnd()
            }
        }
        methods.forEach { method ->
            val descriptor = method.indexOf('(')
            visitMethod(
                Opcodes.ACC_PUBLIC or (if (isInterface) Opcodes.ACC_ABSTRACT else 0),
                method.substring(0, descriptor), method.substring(descriptor), methodSignatures[method], null
            )
        }
        staticMethods.forEach { method ->
            val descriptor = method.indexOf('(')
            visitMethod(staticAccess or Opcodes.ACC_STATIC, method.substring(0, descriptor), method.substring(descriptor), null, null)
        }
        visitEnd()
    }.toByteArray()

    @Test
    fun `should not take overload for override of relocated Java supertype of indirect supertype next to the original one`() {
        // given
        // like an app shading its dependencies, its class app/Mid implementing the relocated Java interface lib/Listener,
        // while the original lib jar is on the classpath as well
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "lib/Other")
        }
        val resolver = overrideResolver(
            classes = mapOf("app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("on(Lapp/shaded/lib/Event;)V", "on(Lapp/shaded/lib/Other;)V"), superName = "app/Mid"
                )
            ),
            unloadableClassFiles = mapOf(
                "lib/Listener" to classFile("lib/Listener", listOf("on(Llib/Event;)V"), isInterface = true),
                "app/shaded/lib/Listener" to classFile(
                    "app/shaded/lib/Listener", listOf("on(Lapp/shaded/lib/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM methods of the owner tell lib/ relocated to app/shaded/lib/, which its supertypes do not,
        // so that the JVM method of the overload, taking the relocated type, is not taken for a shrunk one
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should find relocated Java supertype of indirect supertype by relocated name told by JVM methods of owner`() {
        // given
        // like above, with only the shaded jar on the classpath
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "lib/Other")
        }
        val resolver = overrideResolver(
            classes = mapOf("app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("on(Lapp/shaded/lib/Event;)V", "on(Lapp/shaded/lib/Other;)V"), superName = "app/Mid"
                )
            ),
            unloadableClassFiles = mapOf(
                "app/shaded/lib/Listener" to classFile(
                    "app/shaded/lib/Listener", listOf("on(Lapp/shaded/lib/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell relocated dependencies by JVM methods whose names contain L like a class type`() {
        // given
        // like above, a JVM method name like onLoad, whose L must not be taken for the start of a class type
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("onLoad", "lib/Event")
            functions += functionTaking("onLoad", "lib/Other")
        }
        val resolver = overrideResolver(
            classes = mapOf("app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("onLoad(Lapp/shaded/lib/Event;)V", "onLoad(Lapp/shaded/lib/Other;)V"), superName = "app/Mid"
                )
            ),
            unloadableClassFiles = mapOf(
                "app/shaded/lib/Listener" to classFile(
                    "app/shaded/lib/Listener", listOf("onLoad(Lapp/shaded/lib/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should match relocated parameter types of Java interface of the app by JVM methods whose names contain L`() {
        // given
        val owner = kmClass("app/Owner", supertype = "app/JavaListener").apply {
            functions += functionTaking("onLoad", "lib/Event")
            functions += functionTaking("onLoad", "lib/Other")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("onLoad(Lapp/shaded/lib/Event;)V", "onLoad(Lapp/shaded/lib/Other;)V"),
                    interfaces = listOf("app/JavaListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "app/JavaListener" to classFile("app/JavaListener", listOf("onLoad(Lapp/shaded/lib/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should find Java supertype of indirect supertype relocated to the root package with the classes of its package`() {
        // given
        // like an app shading its dependencies, relocating lib/ to the root package, with only the shaded jar on the classpath
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "lib/Other")
        }
        val resolver = overrideResolver(
            classes = mapOf("app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf("app/Owner" to classFile("app/Owner", listOf("on(LEvent;)V", "on(LOther;)V"), superName = "app/Mid")),
            unloadableClassFiles = mapOf("Listener" to classFile("Listener", listOf("on(LEvent;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM methods of the owner tell the classes of lib/ relocated to the root package, so lib/Listener is looked up there
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell shrunk override of relocated owner next to overload taking class of the same simple name not relocated`() {
        // given
        // like relocated by shading from test/ to shaded/test/, and obfuscated, test/Event to a/b,
        // while the overload takes other/Event, which the relocation does not change
        val owner = kmClass("test/Owner", supertype = "test/Listener").apply {
            functions += functionTaking("sh", "test/Event")
            functions += functionTaking("sh", "other/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "shaded/test/Owner" to classFile(
                    "shaded/test/Owner", listOf("sh(La/b;)V", "sh(Lother/Event;)V"), interfaces = listOf("shaded/test/Listener")
                )
            ),
            unloadableClassFiles = mapOf(
                "shaded/test/Listener" to classFile("shaded/test/Listener", listOf("sh(La/b;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/test/Owner"), it) }

        // then
        // the JVM method of the overload, taking other/Event, cannot be the relocated sh(test/Event)
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell shrunk override of owner relocated to the root package next to overload taking class relocated with it`() {
        // given
        // like relocated by shading from app/ to the root package, and shrunk, removing the JVM method of sh(lib/Event)
        val owner = kmClass("app/Owner", supertype = "lib/Listener").apply {
            functions += functionTaking("sh", "lib/Event")
            functions += functionTaking("sh", "app/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf("Owner" to classFile("Owner", listOf("sh(LEvent;)V"), interfaces = listOf("lib/Listener"))),
            unloadableClassFiles = mapOf("lib/Listener" to classFile("lib/Listener", listOf("sh(Llib/Event;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "Owner"), it) }

        // then
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should find Java supertype by its metadata name in package relocated to the root package only in part`() {
        // given
        // like an app shading its dependencies, relocating lib/Event to the root package, but not lib/Listener,
        // while another jar has a class of the root package of the same simple name
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event")
        }
        val resolver = overrideResolver(
            classes = mapOf("app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf("app/Owner" to classFile("app/Owner", listOf("on(LEvent;)V"), superName = "app/Mid")),
            unloadableClassFiles = mapOf(
                "lib/Listener" to classFile("lib/Listener", listOf("on(LEvent;)V"), isInterface = true),
                "Listener" to classFile("Listener", listOf("other()V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        assert(overrides == listOf(true))
    }

    @Test
    fun `should not take overload for shrunk override when its JVM method differs from another overload only by the packages`() {
        // given
        // like an app shading its dependencies, relocating lib/ to the root package, and lib/sub/ to sub/
        val owner = kmClass("app/Owner", supertype = "lib/Listener").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("onPkg", "lib/Event")
            functions += functionTaking("onPkg", "lib/sub/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("on(LEvent;)V", "onPkg(LEvent;)V", "onPkg(Lsub/Event;)V"), interfaces = listOf("Listener")
                )
            ),
            unloadableClassFiles = mapOf(
                "Listener" to classFile("Listener", listOf("on(LEvent;)V", "onPkg(LEvent;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM methods of the onPkg overloads cannot be told apart, so neither is taken for a shrunk one
        assert(overrides == listOf(true, true, false))
    }

    @Test
    fun `should tell override of Java supertype relocated to the root package next to overloads of the same shape`() {
        // given
        // like an app shading its dependencies, relocating lib/ to the root package, and lib/sub/ to sub/,
        // the overloads all of the same shape, so that their JVM methods cannot tell lib/Event relocated to Event
        val owner = kmClass("app/Owner", supertype = "lib/Listener").apply {
            functions += functionTaking("on", "lib/Event", "ext/Event")
            functions += functionTaking("on", "ext/Event", "lib/Event")
            functions += functionTaking("on", "lib/sub/Event", "ext/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("on(LEvent;Lext/Event;)V", "on(Lext/Event;LEvent;)V", "on(Lsub/Event;Lext/Event;)V"),
                    interfaces = listOf("Listener")
                )
            ),
            unloadableClassFiles = mapOf(
                "lib/Listener" to classFile("lib/Listener", listOf("on(Llib/Event;Lext/Event;)V"), isInterface = true),
                "Listener" to classFile("Listener", listOf("on(LEvent;Lext/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the supertype tells the classes of lib/ relocated to the root package, so Event is matched as lib/Event
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should tell override of Java supertype of owner relocated from enclosing package to the root package next to overloads of the same shape`() {
        // given
        // like relocated by shading from p/ to the root package, p/app/ to app/, p/lib/ to lib/, and p/ext/ to ext/,
        // the overloads all of the same shape, so that their JVM methods cannot tell p/ext/Event relocated to ext/Event
        val owner = kmClass("p/app/Owner", supertype = "p/lib/Listener").apply {
            functions += functionTaking("on", "p/lib/Event", "p/ext/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/lib/sub/Event", "p/ext/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner",
                    listOf("on(Llib/Event;Lext/Event;)V", "on(Lext/Event;Llib/Event;)V", "on(Llib/sub/Event;Lext/Event;)V"),
                    interfaces = listOf("lib/Listener")
                )
            ),
            unloadableClassFiles = mapOf(
                "p/lib/Listener" to classFile("p/lib/Listener", listOf("on(Lp/lib/Event;Lp/ext/Event;)V"), isInterface = true),
                "lib/Listener" to classFile("lib/Listener", listOf("on(Llib/Event;Lext/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "app/Owner"), it) }

        // then
        // the owner relocated from p/app/ to app/ tells the prefix p/ removed from the other packages too
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should tell relocated Java supertype of indirect supertype by its class file next to overloads of the same shape`() {
        // given
        // like an app shading its dependencies, renaming lib/ to app/libs/ and other/ to app/others/,
        // its class app/Mid implementing the relocated Java interface lib/Listener,
        // the overloads of the owner of the same shape, so that their JVM methods cannot tell the relocation,
        // and neither can the package prefix, as each one is renamed differently,
        // with only the shaded jar on the classpath
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "other/Event")
        }
        val resolver = overrideResolver(
            classes = mapOf("app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("on(Lapp/libs/Event;)V", "on(Lapp/others/Event;)V"), superName = "app/Mid"
                ),
                "app/Mid" to classFile("app/Mid", listOf(), interfaces = listOf("app/libs/Listener"))
            ),
            unloadableClassFiles = mapOf(
                "app/libs/Listener" to classFile("app/libs/Listener", listOf("on(Lapp/libs/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // only the class file of app/Mid tells lib/ relocated to app/libs/
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell relocated Java supertype of indirect supertype by its class file too new to be parsed next to overloads of the same shape`() {
        // given
        // like above, the class file of app/Mid of a version ASM cannot parse
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "other/Event")
        }
        val resolver = overrideResolver(
            classes = mapOf("app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("on(Lapp/libs/Event;)V", "on(Lapp/others/Event;)V"), superName = "app/Mid"
                ),
                "app/Mid" to tooNew(classFile("app/Mid", listOf(), interfaces = listOf("app/libs/Listener")))
            ),
            unloadableClassFiles = mapOf(
                "app/libs/Listener" to classFile("app/libs/Listener", listOf("on(Lapp/libs/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the supertypes of app/Mid are read from its class file all the same, telling lib/ relocated to app/libs/
        assert(overrides == listOf(true, false))
    }

    private fun ByteArray.writeShort(offset: Int, value: Int) {
        this[offset] = (value shr 8).toByte()
        this[offset + 1] = value.toByte()
    }

    /**
     * The [classFile] with the constant pool index of the class itself, of its superclass,
     * and of its interfaces, by their positions, replaced, like a malformed one,
     * the index `0xFFFF` out of the constant pool, and the one of [utf8IndexOfName] not of a `Class` entry.
     */
    private fun withSupertypeIndexes(
        classFile: ByteArray,
        superclass: Int? = null,
        interfaces: Map<Int, Int> = emptyMap(),
        thisClass: Int? = null,
        access: Int? = null
    ): ByteArray {
        // the offset of the access flags, followed by this class, the superclass, the interface count, and the interfaces
        val header = ClassReader(classFile).header
        return classFile.copyOf().apply {
            access?.let { writeShort(header, it) }
            thisClass?.let { writeShort(header + 2, it) }
            superclass?.let { writeShort(header + 4, it) }
            interfaces.forEach { (position, index) -> writeShort(header + 8 + 2 * position, index) }
        }
    }

    /**
     * The constant pool index of the `Utf8` entry naming the class of the [classFile], which is not a `Class` entry.
     */
    private fun utf8IndexOfName(classFile: ByteArray): Int {
        val reader = ClassReader(classFile)
        return reader.readUnsignedShort(reader.getItem(reader.readUnsignedShort(reader.header + 2)))
    }

    @Test
    fun `should keep methods of owner whose class file too new to be parsed has malformed supertype indexes`() {
        // given
        // like relocated by shading from test/ to shaded/test/, and obfuscated, test/Event to a/b,
        // while the overload takes other/Event, which the relocation does not change,
        // the class file of the owner of a version ASM cannot parse, its superclass index out of the constant pool,
        // and the index of its second interface not of a Class entry
        val owner = kmClass("test/Owner", supertype = "test/Listener").apply {
            functions += functionTaking("sh", "test/Event")
            functions += functionTaking("sh", "other/Event")
        }
        val ownerClassFile = classFile(
            "shaded/test/Owner",
            listOf("sh(La/b;)V", "sh(Lother/Event;)V"),
            interfaces = listOf("shaded/test/Listener", "shaded/test/Malformed")
        )
        val resolver = overrideResolver(
            classFiles = mapOf(
                "shaded/test/Owner" to tooNew(
                    withSupertypeIndexes(ownerClassFile, superclass = 0xFFFF, interfaces = mapOf(1 to utf8IndexOfName(ownerClassFile)))
                )
            ),
            unloadableClassFiles = mapOf(
                "shaded/test/Listener" to classFile("shaded/test/Listener", listOf("sh(La/b;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/test/Owner"), it) }

        // then
        // only the malformed supertypes are left out, the methods are read all the same:
        // the JVM method of the overload, taking other/Event, cannot be the relocated sh(test/Event)
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should keep methods and supertypes of owner whose class file too new to be parsed has malformed class index`() {
        // given
        // like an app shading its dependencies, the Java interface lib/Listener taking lib2/Event, and lib2 itself,
        // the class file of the owner of a version ASM cannot parse, the index of the class itself out of the constant pool
        val owner = kmClass("app/Owner", supertype = "lib/Listener").apply {
            functions += functionTaking("on", "lib2/Event")
            functions += functionTaking("on", "lib2/Other")
        }
        val ownerClassFile = classFile(
            "app/Owner",
            listOf("on(Lapp/shaded/lib2/Event;)V", "on(Lapp/shaded/lib2/Other;)V"),
            interfaces = listOf("app/shaded/lib/Listener")
        )
        val resolver = overrideResolver(
            classFiles = mapOf("app/Owner" to tooNew(withSupertypeIndexes(ownerClassFile, thisClass = 0xFFFF))),
            unloadableClassFiles = mapOf(
                "app/shaded/lib/Listener" to classFile(
                    "app/shaded/lib/Listener", listOf("on(Lapp/shaded/lib2/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // only the name of the class is unknown, which the class file is not looked up by
        assert(overrides == listOf(true, false))
    }

    /**
     * The [classFile] ending with its only class attribute, the `RuntimeVisibleAnnotations` one,
     * of a single annotation of a single `Int` element, see [classFile], changed in place, like a malformed one,
     * by its offsets from the end of the class file: the attribute count at -19, the index of the attribute name at -17,
     * the attribute length at -15, followed by the annotation count, the index of the annotation type,
     * the element count at -7, the index of the element name, the tag of the element at -3, and the index of its value.
     */
    private fun withAnnotationsAttribute(classFile: ByteArray, change: ByteArray.(end: Int) -> Unit): ByteArray =
        classFile.copyOf().apply { change(size) }

    @Test
    fun `should keep methods and supertypes of owner whose class file too new to be parsed has malformed class attributes`() {
        // given
        // like above, the supertype indexes intact, the class file of the owner of a version ASM cannot parse
        val owner = kmClass("app/Owner", supertype = "lib/Listener").apply {
            functions += functionTaking("on", "lib2/Event")
            functions += functionTaking("on", "lib2/Other")
        }
        val methods = listOf("on(Lapp/shaded/lib2/Event;)V", "on(Lapp/shaded/lib2/Other;)V")
        val interfaces = listOf("app/shaded/lib/Listener")
        val annotated = classFile("app/Owner", methods, interfaces = interfaces, isAnnotated = true)
        val ownerClassFiles = listOf(
            // cut before the count of the class attributes, following the method table
            classFile("app/Owner", methods, interfaces = interfaces).let { it.copyOf(it.size - 2) },
            // the index of the attribute name out of the constant pool
            withAnnotationsAttribute(annotated) { end -> writeShort(end - 17, 0xFFFF) },
            // the attribute longer than the class file, its length of 4 GB
            withAnnotationsAttribute(annotated) { end -> (end - 15 until end - 11).forEach { this[it] = 0xFF.toByte() } },
            // the attribute cut
            annotated.copyOf(annotated.size - 1)
        )

        // when
        val overrides = ownerClassFiles.map { ownerClassFile ->
            val resolver = overrideResolver(
                classFiles = mapOf("app/Owner" to tooNew(ownerClassFile)),
                unloadableClassFiles = mapOf(
                    "app/shaded/lib/Listener" to classFile(
                        "app/shaded/lib/Listener", listOf("on(Lapp/shaded/lib2/Event;)V"), isInterface = true
                    )
                )
            )
            owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }
        }

        // then
        // the supertypes and the method table, preceding the class attributes, are read all the same
        assert(overrides == List(4) { listOf(true, false) })
    }

    @Test
    fun `should not pair supertypes of owner by simple names when its class file too new to be parsed has malformed supertype index`() {
        // given
        // like an app shading its dependencies, a/Base and b/Base, of the same simple name,
        // the class file of the owner of a version ASM cannot parse, the index of its first interface out of the constant pool
        val owner = kmClass("app/Owner", supertype = "a/Base").apply { supertypes += type("b/Base") }
        val resolver = overrideResolver(
            classes = mapOf(
                "app/shaded/a/Base" to kmClass("a/Base", null, "fromA"),
                "app/shaded/b/Base" to kmClass("b/Base", null, "fromB")
            ),
            classFiles = mapOf(
                "app/Owner" to tooNew(
                    withSupertypeIndexes(
                        classFile("app/Owner", "app/shaded/a/Base", "app/shaded/b/Base"), interfaces = mapOf(0 to 0xFFFF)
                    )
                )
            )
        )

        // when
        val overrides = listOf(
            resolver.isOverride(OverrideResolver.Owner(owner), function("fromA")),
            resolver.isOverride(OverrideResolver.Owner(owner), function("fromB"))
        )

        // then
        // the only supertype left, app/shaded/b/Base, is not taken for the relocated a/Base, nor for any other one,
        // as the supertype left out might be of the same simple name
        assert(overrides == listOf(false, false))
    }

    @Test
    fun `should tell overrides of generic Java supertype which cannot be loaded by its class file too new to be parsed`() {
        // given
        // like a Java interface whose own supertype is missing from the classpath, compiled for a JVM newer than ASM knows,
        // its type variable told only by the generic signature of the class
        val owner = kmClass("app/Owner").apply {
            supertypes += type("lib/Listener").apply { arguments += KmTypeProjection(KmVariance.INVARIANT, type("lib/Event")) }
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "lib/Other")
        }
        val listener = ClassWriter(0).apply {
            visit(
                Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT or Opcodes.ACC_INTERFACE,
                "lib/Listener", "<T:Ljava/lang/Object;>Ljava/lang/Object;", "java/lang/Object", null
            )
            visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, "on", "(Ljava/lang/Object;)V", "(TT;)V", null)
            visitEnd()
        }.toByteArray()
        val resolver = overrideResolver(unloadableClassFiles = mapOf("lib/Listener" to tooNew(listener)))

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        assert(overrides == listOf(true, false))
    }

    /**
     * The class file of a class of the [internalName], extending `lib/Base`, and implementing `lib/Listener`,
     * annotated with `lib/Marker`, of an element of each kind, and, if it [isKotlin], with a Kotlin `Metadata`,
     * which cannot be read, [isVisible] at runtime, like the compiler writes it, or not.
     */
    private fun annotatedClassFile(internalName: String, isKotlin: Boolean = false, isVisible: Boolean = true): ByteArray =
        ClassWriter(0).apply {
            visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, internalName, null, "lib/Base", arrayOf("lib/Listener"))
            visitAnnotation("Llib/Marker;", true).apply {
                visit("count", 1)
                visit("name", "marker")
                visit("type", Type.getObjectType("lib/Event"))
                visit("ints", intArrayOf(1, 2))
                visitEnum("kind", "Llib/Kind;", "FIRST")
                visitAnnotation("nested", "Llib/Nested;").apply {
                    visit("flag", true)
                    visitEnd()
                }
                visitArray("values").apply {
                    visit(null, 1L)
                    visit(null, 2.0)
                    visitEnd()
                }
                visitEnd()
            }
            if (isKotlin) {
                visitAnnotation("Lkotlin/Metadata;", isVisible).apply {
                    visit("k", 1)
                    visitEnd()
                }
            }
            visitEnd()
        }.toByteArray()

    @Test
    fun `should tell supertypes of Java class which cannot be loaded by its class file too new to be parsed`() {
        // given
        val resolver = overrideResolver(unloadableClassFiles = mapOf("lib/Mid" to tooNew(annotatedClassFile("lib/Mid"))))

        // when
        val supertypes = resolver.unloadableJavaSupertypeNames("lib/Mid")

        // then
        // the annotation of the class is not the Kotlin metadata
        assert(supertypes == listOf("lib/Base", "lib/Listener"))
    }

    @Test
    fun `should not take class file too new to be parsed of Kotlin class which cannot be loaded for Java class`() {
        // given
        // the metadata following another annotation, whose elements are skipped
        val resolver = overrideResolver(
            unloadableClassFiles = mapOf(
                "lib/Mid" to tooNew(annotatedClassFile("lib/Mid", isKotlin = true)),
                "lib/Invisible" to tooNew(annotatedClassFile("lib/Invisible", isKotlin = true, isVisible = false))
            )
        )

        // when
        val supertypes = listOf("lib/Mid", "lib/Invisible").map { resolver.unloadableJavaSupertypeNames(it) }

        // then
        // the JVM methods of a Kotlin class are not its Kotlin members
        assert(supertypes == List(2) { emptyList<String>() })
    }

    @Test
    fun `should not take class file too new to be parsed of another class for Java class which cannot be loaded`() {
        // given
        // like the class file found for a name differing only in case
        val resolver = overrideResolver(unloadableClassFiles = mapOf("lib/mid" to tooNew(annotatedClassFile("lib/Mid"))))

        // when
        val supertypes = resolver.unloadableJavaSupertypeNames("lib/mid")

        // then
        assert(supertypes == emptyList<String>())
    }

    @Test
    fun `should not take class file of malformed supertype index for Java class which cannot be loaded`() {
        // given
        // the index of the interface out of the constant pool, in a class file ASM can parse otherwise, and in one it cannot
        val resolver = overrideResolver(
            unloadableClassFiles = mapOf(
                "lib/Mid" to withSupertypeIndexes(annotatedClassFile("lib/Mid"), interfaces = mapOf(0 to 0xFFFF)),
                "lib/New" to tooNew(withSupertypeIndexes(annotatedClassFile("lib/New"), interfaces = mapOf(0 to 0xFFFF)))
            )
        )

        // when
        val supertypes = listOf("lib/Mid", "lib/New").map { resolver.unloadableJavaSupertypeNames(it) }

        // then
        // a Java class of a supertype left out would miss the members it inherits, so it stays unknown
        assert(supertypes == List(2) { emptyList<String>() })
    }

    @Test
    fun `should not take class file of supertype index which ASM lets through for Java class which cannot be loaded`() {
        // given
        // the index of the interface 0, which ASM reads as no name, or of a Utf8 entry, which ASM reads as an unrelated name,
        // in a class file ASM can parse otherwise, and in one it cannot
        val classFiles = listOf(0, utf8IndexOfName(annotatedClassFile("lib/Mid"))).flatMap { index ->
            val classFile = withSupertypeIndexes(annotatedClassFile("lib/Mid"), interfaces = mapOf(0 to index))
            listOf(classFile, tooNew(classFile))
        }

        // when
        val supertypes = classFiles.map { classFile ->
            overrideResolver(unloadableClassFiles = mapOf("lib/Mid" to classFile)).unloadableJavaSupertypeNames("lib/Mid")
        }

        // then
        // like an index out of the constant pool, the interface is left out, so the class stays unknown
        assert(supertypes == List(4) { emptyList<String>() })
    }

    @Test
    fun `should not pair supertypes of owner by simple names when its class file has supertype index which ASM lets through`() {
        // given
        // like above, the index of the first interface 0, or of a Utf8 entry, in a class file ASM can parse otherwise
        val owner = kmClass("app/Owner", supertype = "a/Base").apply { supertypes += type("b/Base") }
        val ownerClassFile = classFile("app/Owner", "app/shaded/a/Base", "app/shaded/b/Base")
        val ownerClassFiles = listOf(0, utf8IndexOfName(ownerClassFile)).map { index ->
            withSupertypeIndexes(ownerClassFile, interfaces = mapOf(0 to index))
        }

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "app/shaded/a/Base" to kmClass("a/Base", null, "fromA"),
                    "app/shaded/b/Base" to kmClass("b/Base", null, "fromB")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("fromA")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("fromB"))
            )
        }

        // then
        assert(overrides == List(2) { listOf(false, false) })
    }

    /**
     * The [classFile] with the index of its first interface, or of its superclass, unless [ofInterface],
     * replaced by 0, by one out of the constant pool, and by the one of a `Utf8` entry, see [withSupertypeIndexes],
     * each as it is, which ASM parses, but for the index out of the constant pool, and too new to be parsed.
     */
    private fun withMalformedSupertypeIndexes(
        classFile: ByteArray,
        ofInterface: Boolean = true,
        indexes: List<Int> = listOf(0, 0xFFFF, utf8IndexOfName(classFile))
    ): List<ByteArray> =
        indexes.flatMap { index ->
            val malformed = if (ofInterface) {
                withSupertypeIndexes(classFile, interfaces = mapOf(0 to index))
            } else {
                withSupertypeIndexes(classFile, superclass = index)
            }
            listOf(malformed, tooNew(malformed))
        }

    @Test
    fun `should pair supertype of owner by its simple name which no other supertype has when its class file has malformed supertype index`() {
        // given
        // like an app shading its dependencies, lib/Base and other/Listener, of different packages,
        // the index of the interface of the owner, or the one of its superclass, malformed
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("other/Listener") }
        val ownerClassFiles = withMalformedSupertypeIndexes(
            classFile("app/Owner", listOf(), superName = "app/shaded/lib/Base", interfaces = listOf("app/shaded/other/Listener"))
        ) + withMalformedSupertypeIndexes(
            classFile("app/Owner", listOf(), superName = "app/shaded/other/Listener", interfaces = listOf("app/shaded/lib/Base")),
            ofInterface = false
        )

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/Base" to kmClass("lib/Base", null, "original"),
                    "app/shaded/lib/Base" to kmClass("lib/Base", null, "relocated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocated"))
            )
        }

        // then
        // the supertype left out is the relocated other/Listener, of another simple name, and of another package,
        // so that app/shaded/lib/Base is the relocated lib/Base
        assert(overrides == List(12) { listOf(false, true) })
    }

    @Test
    fun `should not pair supertype of owner next to one of its package left out when its class file has malformed supertype index`() {
        // given
        // like a library split by shading, lib/Base relocated to s1/, and lib/Listener to s2/,
        // which the class file as it is does not tell a relocation of the package by, the index of the first interface malformed
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/Listener") }
        val ownerClassFile = classFile("app/Owner", "s1/Base", "s2/Listener")
        val ownerClassFiles = listOf(ownerClassFile) + withMalformedSupertypeIndexes(ownerClassFile)

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "relocated"),
                    "s2/Base" to kmClass("s2/Base", null, "unrelated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocated")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("unrelated"))
            )
        }

        // then
        // s2/Listener, the only supertype left, does not tell lib/ relocated to s2/, as the one left out might tell otherwise,
        // so that lib/Base is not the unrelated s2/Base, while the class file as it is tells lib/Base in s1/, see below
        assert(overrides == listOf(listOf(true, false)) + List(6) { listOf(false, false) })
    }

    @Test
    fun `should not pair supertype of owner with marker interface of its simple name when its class file has malformed supertype index`() {
        // given
        // like an app shading its dependencies, and the standard library, implementing kotlin/collections/List,
        // which is java/util/List for the JVM, next to the marker interface the compiler adds, and lib/KMappedMarker, whose index is malformed
        val owner = kmClass("app/Owner", supertype = "lib/KMappedMarker").apply { supertypes += type("kotlin/collections/List") }
        val ownerClassFiles = withMalformedSupertypeIndexes(
            classFile("app/Owner", "s/lib/KMappedMarker", "java/util/List", "s/kotlin/jvm/internal/markers/KMappedMarker")
        )

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/KMappedMarker" to kmClass("lib/KMappedMarker", null, "mark"),
                    "s/kotlin/jvm/internal/markers/KMappedMarker" to kmClass("kotlin/jvm/internal/markers/KMappedMarker", null, "unrelated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("mark")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("unrelated"))
            )
        }

        // then
        // the marker interface is of no supertype of the metadata, so that it is not the relocated lib/KMappedMarker
        assert(overrides == List(6) { listOf(true, false) })
    }

    @Test
    fun `should not pair supertype of owner when its class file of malformed supertype index has more supertypes than its metadata`() {
        // given
        // like an interface added by a bytecode tool, of the simple name of the supertype whose index is malformed
        val owner = kmClass("app/Owner", supertype = "lib/Marker")
        val ownerClassFiles = withMalformedSupertypeIndexes(classFile("app/Owner", "s/lib/Marker", "tool/Marker"))

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/Marker" to kmClass("lib/Marker", null, "mark"),
                    "tool/Marker" to kmClass("tool/Marker", null, "unrelated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("mark")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("unrelated"))
            )
        }

        // then
        // one of the two interfaces is of no supertype of the metadata, which might be the one left
        assert(overrides == List(6) { listOf(true, false) })
    }

    @Test
    fun `should not take class file of malformed superclass index of module descriptor or Object for Java class which cannot be loaded`() {
        // given
        // the access flags of a module descriptor, or the name of java/lang/Object, which have no superclass,
        // next to a superclass index out of the constant pool, or of a Utf8 entry, in a class file ASM can parse, and in one it cannot
        val classFiles = listOf(
            "lib/Mid" to withSupertypeIndexes(annotatedClassFile("lib/Mid"), access = Opcodes.ACC_MODULE),
            "java/lang/Object" to annotatedClassFile("java/lang/Object")
        ).flatMap { (name, classFile) ->
            withMalformedSupertypeIndexes(classFile, ofInterface = false, indexes = listOf(0xFFFF, utf8IndexOfName(classFile)))
                .map { name to it }
        }

        // when
        val supertypes = classFiles.map { (name, classFile) ->
            overrideResolver(unloadableClassFiles = mapOf(name to classFile)).unloadableJavaSupertypeNames(name)
        }

        // then
        // only the superclass index 0 tells no superclass, any other one is left out, so the class stays unknown
        assert(supertypes == List(8) { emptyList<String>() })
    }

    @Test
    fun `should not pair supertype of owner with JDK class of its simple name when its class file has malformed supertype index`() {
        // given
        // like an app shading its dependencies, implementing kotlin/collections/MutableList, which is java/util/List for the JVM,
        // and lib/List, whose index is malformed
        val owner = kmClass("app/Owner", supertype = "lib/List").apply { supertypes += type("kotlin/collections/MutableList") }
        val ownerClassFiles = withMalformedSupertypeIndexes(classFile("app/Owner", "app/shaded/lib/List", "java/util/List"))

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/List" to kmClass("lib/List", null, "original"),
                    "java/util/List" to kmClass("lib/List", null, "fromJava")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("fromJava"))
            )
        }

        // then
        // java/util/List, the only supertype left, is not the relocated lib/List, as no class is relocated to a JDK package
        assert(overrides == List(6) { listOf(true, false) })
    }

    @Test
    fun `should not pair supertype of owner with relocated built-in supertype of its simple name when its class file has malformed supertype index`() {
        // given
        // like an app shading its dependencies, and the standard library, implementing kotlin/Function1,
        // which is kotlin/jvm/functions/Function1 for the JVM, and lib/Function1, whose index is malformed
        val owner = kmClass("app/Owner", supertype = "lib/Function1").apply { supertypes += type("kotlin/Function1") }
        val ownerClassFiles = withMalformedSupertypeIndexes(
            classFile("app/Owner", "app/shaded/lib/Function1", "app/shaded/kotlin/jvm/functions/Function1")
        )

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/Function1" to kmClass("lib/Function1", null, "original"),
                    "app/shaded/kotlin/jvm/functions/Function1" to kmClass("lib/Function1", null, "fromStdlib")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("fromStdlib"))
            )
        }

        // then
        // the only supertype left might be of either supertype of the metadata of its simple name, so that neither is paired
        assert(overrides == List(6) { listOf(true, false) })
    }

    /**
     * The [classFile] with the `Class` entry of its first interface malformed, behind its valid index:
     * of the name index 0, of one out of the constant pool, and of the one of the `Class` entry of the class itself,
     * which is not a `Utf8` one, each as it is, and too new to be parsed.
     */
    private fun withMalformedInterfaceEntries(classFile: ByteArray): List<ByteArray> {
        val reader = ClassReader(classFile)
        val nameIndexOffset = reader.getItem(reader.readUnsignedShort(reader.header + 8))
        return listOf(0, 0xFFFF, reader.readUnsignedShort(reader.header + 2)).flatMap { nameIndex ->
            val malformed = classFile.copyOf().apply { writeShort(nameIndexOffset, nameIndex) }
            listOf(malformed, tooNew(malformed))
        }
    }

    @Test
    fun `should not take class file of malformed Class entry of supertype for Java class which cannot be loaded`() {
        // given
        val classFiles = withMalformedInterfaceEntries(annotatedClassFile("lib/Mid"))

        // when
        val supertypes = classFiles.map { classFile ->
            overrideResolver(unloadableClassFiles = mapOf("lib/Mid" to classFile)).unloadableJavaSupertypeNames("lib/Mid")
        }

        // then
        // like behind a malformed index, the interface is left out, so the class stays unknown
        assert(supertypes == List(6) { emptyList<String>() })
    }

    @Test
    fun `should not pair supertypes of owner by simple names when its class file has malformed Class entry of supertype`() {
        // given
        // like above, a/Base and b/Base of the same simple name, the Class entry of the first interface malformed
        val owner = kmClass("app/Owner", supertype = "a/Base").apply { supertypes += type("b/Base") }
        val ownerClassFiles = withMalformedInterfaceEntries(classFile("app/Owner", "app/shaded/a/Base", "app/shaded/b/Base"))

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "app/shaded/a/Base" to kmClass("a/Base", null, "fromA"),
                    "app/shaded/b/Base" to kmClass("b/Base", null, "fromB")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("fromA")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("fromB"))
            )
        }

        // then
        assert(overrides == List(6) { listOf(false, false) })
    }

    @Test
    fun `should not take class file of no superclass for Java class which cannot be loaded`() {
        // given
        // the superclass index 0, which only java/lang/Object has, in a class file ASM can parse, and in one it cannot
        val classFile = withSupertypeIndexes(annotatedClassFile("lib/Mid"), superclass = 0)

        // when
        val supertypes = listOf(classFile, tooNew(classFile)).map {
            overrideResolver(unloadableClassFiles = mapOf("lib/Mid" to it)).unloadableJavaSupertypeNames("lib/Mid")
        }

        // then
        // a Java class of the superclass left out would miss the members it inherits, so it stays unknown
        assert(supertypes == List(2) { emptyList<String>() })
    }

    @Test
    fun `should not pair supertypes of owner by simple names when its class file has no superclass`() {
        // given
        // like above, a/Base and b/Base of the same simple name, the superclass index 0
        val owner = kmClass("app/Owner", supertype = "a/Base").apply { supertypes += type("b/Base") }
        val classFile = withSupertypeIndexes(
            classFile("app/Owner", listOf(), superName = "app/shaded/a/Base", interfaces = listOf("app/shaded/b/Base")), superclass = 0
        )

        // when
        val overrides = listOf(classFile, tooNew(classFile)).map {
            val resolver = overrideResolver(
                classes = mapOf(
                    "app/shaded/a/Base" to kmClass("a/Base", null, "fromA"),
                    "app/shaded/b/Base" to kmClass("b/Base", null, "fromB")
                ),
                classFiles = mapOf("app/Owner" to it)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("fromA")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("fromB"))
            )
        }

        // then
        // the only supertype left, app/shaded/b/Base, is not taken for the relocated a/Base
        assert(overrides == List(2) { listOf(false, false) })
    }

    @Test
    fun `should not take class file of supertype named like an array for Java class which cannot be loaded`() {
        // given
        // a valid Class entry of the interface, or of the superclass, whose name is the one of an array type, which is no class,
        // in a class file ASM can parse, and in one it cannot
        val classFiles = listOf(
            classFile("lib/Mid", listOf(), interfaces = listOf("[ib/I2")),
            classFile("lib/Mid", listOf(), superName = "[Llib/Base;")
        ).flatMap { listOf(it, tooNew(it)) }

        // when
        val supertypes = classFiles.map { classFile ->
            overrideResolver(unloadableClassFiles = mapOf("lib/Mid" to classFile)).unloadableJavaSupertypeNames("lib/Mid")
        }

        // then
        // an array type is no class to extend, or to implement, so the class stays unknown, like one of a malformed supertype index
        assert(supertypes == List(4) { emptyList<String>() })
    }

    @Test
    fun `should not take class file of supertype of empty name for Java class which cannot be loaded`() {
        // given
        // a valid Class entry of the interface, or of the superclass, whose name is empty, which is no class,
        // in a class file ASM can parse, and in one it cannot
        val classFiles = listOf(
            classFile("lib/Mid", listOf("run()V"), interfaces = listOf("lib/I1", "")),
            classFile("lib/Mid", listOf("run()V"), superName = "")
        ).flatMap { listOf(it, tooNew(it)) }
        val owner = kmClass("app/Owner", supertype = "lib/Mid")

        // when
        val told = classFiles.map { classFile ->
            val resolver = overrideResolver(unloadableClassFiles = mapOf("lib/Mid" to classFile))
            resolver.unloadableJavaSupertypeNames("lib/Mid") to resolver.isOverride(OverrideResolver.Owner(owner), function("run"))
        }

        // then
        // the class stays unknown, like one of a supertype named like an array type, its members not told
        assert(told == List(4) { emptyList<String>() to false })
    }

    @Test
    fun `should read Java class which cannot be loaded reached raw when its type variable is bounded by class named like an array`() {
        // given
        // lib/Mid extends the raw lib/Gen, whose type variable is bounded by a class named like an array type, or of an empty name,
        // which is no class to erase the type variable to, in a class file ASM can parse, and in one it cannot
        val owner = kmClass("app/Owner", supertype = "lib/Mid")
        val classFiles = listOf("L[x;", "L;", "[Ljava/lang/String;").flatMap { bound ->
            val gen = classFile(
                "lib/Gen", listOf("base()V", "take(Ljava/lang/Object;)V"), signature = "<T:$bound>Ljava/lang/Object;",
                methodSignatures = mapOf("take(Ljava/lang/Object;)V" to "(TT;)V")
            )
            listOf(gen, tooNew(gen))
        }

        // when
        val overrides = classFiles.map { gen ->
            val resolver = overrideResolver(
                unloadableClassFiles = mapOf("lib/Mid" to classFile("lib/Mid", listOf("run()V"), superName = "lib/Gen"), "lib/Gen" to gen)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("run")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("base"))
            )
        }

        // then
        // the signature is malformed, so the class is read like one without a generic signature,
        // but for the array type, which the class signature grammar allows as a bound, unlike Java, of an unknown erasure here
        assert(overrides == List(6) { listOf(true, true) })
    }

    @Test
    fun `should read supertypes of Java class which cannot be loaded from its class file when its generic signature names no class`() {
        // given
        // the generic signature of lib/Mid naming an array type, a type variable, or a class named like an array type,
        // as a supertype, which the class file names lib/Base and lib/I, in a class file ASM can parse, and in one it cannot
        val owner = kmClass("app/Owner", supertype = "lib/Mid")
        val signatures = listOf(
            "[Llib/Base;Llib/I;", "Llib/Base;[Llib/I;", "<T:Ljava/lang/Object;>TT;Llib/I;", "Llib/Base;L[ib/I;", "L;Llib/I;"
        )
        val classFiles = signatures.flatMap { signature ->
            val mid = classFile("lib/Mid", listOf("run()V"), superName = "lib/Base", interfaces = listOf("lib/I"), signature = signature)
            listOf(mid, tooNew(mid))
        }

        // when
        val overrides = classFiles.map { mid ->
            val resolver = overrideResolver(
                unloadableClassFiles = mapOf(
                    "lib/Mid" to mid,
                    "lib/Base" to classFile("lib/Base", listOf("base()V")),
                    "lib/I" to classFile("lib/I", listOf("i()V"), isInterface = true)
                )
            )
            listOf("run", "base", "i").map { resolver.isOverride(OverrideResolver.Owner(owner), function(it)) }
        }

        // then
        // like a malformed generic signature, it is left out, as reflection does for a loaded class
        assert(overrides == List(10) { listOf(true, true, true) })
    }

    @Test
    fun `should not pair supertype of owner named like an array type in its class file as relocated`() {
        // given
        // a valid Class entry of the class file of app/Owner, named like an array type, [ib/Base, of the simple name of lib/Base,
        // which is no class, and no relocation of lib/ to [ib/, in a class file ASM can parse, and in one it cannot
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/Other") }
        val ownerClassFile = classFile("app/Owner", listOf(), interfaces = listOf("[ib/Base", "lib/Other"))
        val lookedUp = mutableListOf<String>()
        val classes = mapOf("lib/Base" to kmClass("lib/Base", null, "base"), "lib/Other" to kmClass("lib/Other", null, "other"))

        // when
        val overrides = listOf(ownerClassFile, tooNew(ownerClassFile)).map {
            val resolver = overrideResolver(
                classFiles = mapOf("app/Owner" to it),
                loadKmClass = { name -> lookedUp += name; classes[name] }
            )
            listOf("base", "other").map { member -> resolver.isOverride(OverrideResolver.Owner(owner), function(member)) }
        }

        // then
        // the supertype is left out, like of a malformed index, lib/Base looked up by its metadata name
        assert(overrides == List(2) { listOf(true, true) })
        assert(lookedUp.none { it.startsWith('[') })
    }

    @Test
    fun `should not pair supertypes of owner by simple names when its class file names one of them by no class name next to interface added by bytecode tool`() {
        // given
        // like a package renamed, old/ to renamed/, the class file naming renamed/Listener by an empty name, or one of an array type,
        // which is no class, next to an interface of its simple name added by a bytecode tool, tool/Listener
        val owner = kmClass("app/Owner", supertype = "old/Base").apply { supertypes += type("old/Listener") }
        val ownerClassFiles = listOf("", "[Lrenamed/Listener;").map { classFile("app/Owner", listOf(), interfaces = listOf("renamed/Base", it, "tool/Listener")) }

        // when
        val overrides = ownerClassFiles.flatMap { listOf(it, tooNew(it)) }.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "renamed/Base" to kmClass("renamed/Base", null, "base"),
                    "renamed/Listener" to kmClass("renamed/Listener", null, "listen"),
                    "tool/Listener" to kmClass("tool/Listener", null, "tool")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            resolver.isOverride(OverrideResolver.Owner(owner), function("tool"))
        }

        // then
        // tool/Listener is paired with old/Listener by its simple name, next to renamed/Base, which tells old/ relocated to two packages,
        // but a class file naming a supertype by no class name might name the one it stands for so, which then tells nothing
        assert(overrides == List(4) { false })
    }

    @Test
    fun `should find supertype of package of relocated owner when its class file names it by an array type of its simple name`() {
        // given
        // like a library relocated by shading, lib/Impl found as s1/Impl, the class file naming lib/Base by a name of an array type,
        // [1/Base, which is no relocation of lib/, while the relocation of the owner tells lib/Base in s1/
        val owner = kmClass("lib/Impl", supertype = "lib/Base").apply { supertypes += type("lib/Listener") }
        val ownerClassFile = classFile("s1/Impl", listOf(), interfaces = listOf("[1/Base", "s2/Listener"))

        // when
        val overrides = listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf("s1/Base" to kmClass("lib/Base", null, "base"), "s2/Listener" to kmClass("lib/Listener", null, "listen")),
                classFiles = mapOf("s1/Impl" to classFile)
            )
            resolver.isOverride(OverrideResolver.Owner(owner, "s1/Impl"), function("base"))
        }

        // then
        assert(overrides == List(2) { true })
    }

    @Test
    fun `should find supertype relocated with prefix of relocated owner next to supertype of its package left out`() {
        // given
        // like an app relocated by the prefix shaded/, with lib/sub/ relocated alike, while lib/ is relocated to s1/,
        // the index of lib/sub/X malformed, so that lib/sub/Listener tells only its own class, not its package
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/sub/Listener")
            supertypes += type("lib/sub/X")
        }
        val ownerClassFile = classFile("shaded/app/Owner", "s1/Base", "shaded/lib/sub/Listener", "shaded/lib/sub/X")
        val ownerClassFiles = listOf(0, 0xFFFF, utf8IndexOfName(ownerClassFile)).flatMap { index ->
            val malformed = withSupertypeIndexes(ownerClassFile, interfaces = mapOf(2 to index))
            listOf(malformed, tooNew(malformed))
        }

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "base"),
                    "shaded/lib/sub/Listener" to kmClass("lib/sub/Listener", null, "listen")
                ),
                classFiles = mapOf("shaded/app/Owner" to classFile)
            )
            listOf("base", "listen").map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), function(it)) }
        }

        // then
        assert(overrides == List(6) { listOf(true, true) })
    }

    @Test
    fun `should not locate supertype of owner found by its own name at copy of it which Java supertype names`() {
        // given
        // like an app not relocated, implementing the original lib/X, of first() and fourth(), and a Java interface
        // implementing s3/X, a copy of another version of lib/X relocated alone, of first() and third(), in either order
        val classes = mapOf(
            "lib/X" to kmClass("lib/X", null, "first", "fourth"),
            "s3/X" to kmClass("lib/X", null, "first", "third")
        )
        val owners = listOf(listOf("app/JMid", "lib/X"), listOf("lib/X", "app/JMid")).map { supertypes ->
            kmClass("app/Owner").apply { supertypes.forEach { this.supertypes += type(it) } } to supertypes
        }

        // when
        val results = owners.flatMap { (owner, supertypes) ->
            val ownerClassFile = classFile("app/Owner", *supertypes.toTypedArray())
            listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
                val resolver = overrideResolver(
                    classes = classes,
                    classFiles = mapOf("app/Owner" to classFile),
                    unloadableClassFiles = mapOf(
                        "app/JMid" to classFile("app/JMid", listOf(), interfaces = listOf("s3/X"), isInterface = true)
                    )
                )
                val overrides = listOf("first", "third", "fourth").map {
                    resolver.isOverride(OverrideResolver.Owner(owner), function(it))
                }
                overrides to resolver.locatedName(OverrideResolver.Owner(owner), "lib/X")
            }
        }

        // then
        // the owner's own lib/X is found by its name, while the copy, taken apart, is not taken for where it is found
        assert(results == List(4) { listOf(true, true, true) to null })
    }

    @Test
    fun `should tell members of copy which Java supertype names apart from original which owner reaches through Kotlin supertype`() {
        // given
        // like an app not relocated, reaching the original lib/X, of first() and fourth(), only through a Kotlin interface,
        // and s3/X, a copy of another version of lib/X relocated alone, of first() and third(), through a Java interface,
        // the copy reached first, or last, or both through the Kotlin interface
        val classes = mapOf(
            "lib/X" to kmClass("lib/X", null, "first", "fourth"),
            "s3/X" to kmClass("lib/X", null, "first", "third"),
            "kmid/KL" to kmClass("kmid/KL", "lib/X"),
            "kmid/KB" to kmClass("kmid/KB", "app/JMid").apply { supertypes += type("lib/X") }
        )
        val owners = listOf(listOf("app/JMid", "kmid/KL"), listOf("kmid/KL", "app/JMid"), listOf("kmid/KB")).map { supertypes ->
            kmClass("app/Owner").apply { supertypes.forEach { this.supertypes += type(it) } } to supertypes
        }

        // when
        val overrides = owners.flatMap { (owner, supertypes) ->
            val ownerClassFile = classFile("app/Owner", *supertypes.toTypedArray())
            listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
                val resolver = overrideResolver(
                    classes = classes,
                    classFiles = mapOf("app/Owner" to classFile),
                    unloadableClassFiles = mapOf(
                        "app/JMid" to classFile("app/JMid", listOf(), interfaces = listOf("s3/X"), isInterface = true)
                    )
                )
                listOf("first", "third", "fourth").map { resolver.isOverride(OverrideResolver.Owner(owner), function(it)) }
            }
        }

        // then
        // kotlinc links the copy apart from the original lib/X, the class of its metadata name, found by that name,
        // whichever is reached first, like it does next to a direct supertype
        assert(overrides == List(6) { listOf(true, true, true) })
    }

    @Test
    fun `should not tell copy which Java supertype names apart from original found by its metadata name next to supertype of copy relocated`() {
        // given
        // like s3/Z, a copy of another version of lib/Z, of z2(), copied with s3/X, which its class file names,
        // its metadata naming lib/X, the original of which is relocated alone, to sh/lib/X, as the class file of lib/Z tells,
        // next to the original lib/Z, of z1(), which the owner does not reach, as kotlinc does not
        val classes = mapOf(
            "lib/Z" to kmClass("lib/Z", "lib/X", "z1"),
            "s3/Z" to kmClass("lib/Z", "lib/X", "z2"),
            "s3/X" to kmClass("lib/X", null, "first", "third"),
            "sh/lib/X" to kmClass("lib/X", null, "first", "fourth")
        )
        val owner = kmClass("app/Owner", "app/JMid")

        // when
        val resolver = overrideResolver(
            classes = classes,
            classFiles = mapOf(
                "app/Owner" to classFile("app/Owner", "app/JMid"),
                "s3/Z" to classFile("s3/Z", "s3/X"),
                "lib/Z" to classFile("lib/Z", "sh/lib/X")
            ),
            unloadableClassFiles = mapOf("app/JMid" to classFile("app/JMid", listOf(), interfaces = listOf("s3/Z"), isInterface = true))
        )
        val overrides = listOf("z1", "z2").map { resolver.isOverride(OverrideResolver.Owner(owner), function(it)) }

        // then
        // the copy taken for the original relocated with the library, as when the class of its metadata name is not found,
        // where kotlinc, seeing the classes not relocated, takes z2() of the copy, not z1() of the original
        assert(overrides == listOf(false, true))
    }

    @Test
    fun `should find supertype relocated with prefix of relocated owner whose package is relocated elsewhere only through enclosing package`() {
        // given
        // like an app relocated by the prefix shaded/, with lib/sub/Listener relocated alike, while lib/ is relocated to s1/,
        // and lib/sub/ to two packages, s2/ and s3/, so that only the relocation of lib/ would locate lib/sub/Listener, in s1/sub/
        val owner = kmClass("app/Owner", supertype = "lib/sub/SubBase").apply {
            supertypes += type("lib/sub/Y")
            supertypes += type("lib/sub/Listener")
            supertypes += type("lib/Other")
        }
        val ownerClassFile = classFile("shaded/app/Owner", "s2/SubBase", "s3/Y", "shaded/lib/sub/Listener", "s1/Other")
        val classes = mapOf(
            "s2/SubBase" to kmClass("lib/sub/SubBase", null, "subBase"),
            "s3/Y" to kmClass("lib/sub/Y", null, "y"),
            "shaded/lib/sub/Listener" to kmClass("lib/sub/Listener", null, "subListen"),
            "s1/Other" to kmClass("lib/Other", null, "other")
        )

        // when
        val overrides = listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
            val resolver = overrideResolver(classes = classes, classFiles = mapOf("shaded/app/Owner" to classFile))
            listOf("subBase", "y", "subListen", "other").map {
                resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), function(it))
            }
        }

        // then
        // the class file names lib/sub/Listener where the prefix of the owner guesses it, told then like a split package
        assert(overrides == List(2) { listOf(true, true, true, true) })
    }

    @Test
    fun `should find relocated supertype which the class file names next to Java supertype naming another copy of it reached first`() {
        // given
        // like an app shading its dependencies, lib/sub/Listener relocated to s2/, its Java interface, a supertype before it,
        // implementing another class of the metadata name lib/sub/Listener: the original one, or another copy, by its JVM name
        val owner = kmClass("app/Owner", supertype = "app/JMid").apply {
            supertypes += type("lib/Base")
            supertypes += type("lib/sub/Listener")
        }
        val classes = mapOf(
            "s1/Base" to kmClass("lib/Base", null, "base"),
            "s2/Listener" to kmClass("lib/sub/Listener", null, "relocated"),
            "lib/sub/Listener" to kmClass("lib/sub/Listener", null, "original"),
            "s3/Listener" to kmClass("lib/sub/Listener", null, "third")
        )
        val owners = listOf("app/Owner" to "app/JMid", "shaded/app/Owner" to "shaded/app/JMid")

        // when
        val overrides = owners.flatMap { (ownerName, javaMidName) ->
            val ownerClassFile = classFile(ownerName, javaMidName, "s1/Base", "s2/Listener")
            listOf("lib/sub/Listener", "s3/Listener").flatMap { implemented ->
                listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
                    val resolver = overrideResolver(
                        classes = classes,
                        classFiles = mapOf(ownerName to classFile),
                        unloadableClassFiles = mapOf(
                            javaMidName to classFile(javaMidName, listOf(), interfaces = listOf(implemented), isInterface = true)
                        )
                    )
                    listOf("base", "relocated").map { resolver.isOverride(OverrideResolver.Owner(owner, ownerName), function(it)) }
                }
            }
        }

        // then
        // the supertype the class file of the owner names is the owner's own, whichever supertype names its metadata name first
        assert(overrides == List(8) { listOf(true, true) })
    }

    @Test
    fun `should find supertype which class file of owner names by its metadata name next to Java supertype naming another copy of it taken apart`() {
        // given
        // like an app not relocated, its Java interface, a supertype before lib/sub/Listener, implementing another class
        // of the metadata name lib/sub/Listener, by its JVM name: a copy relocated to s3/ or s2/, while the class file of the owner
        // names lib/sub/Listener itself, and lib/Base either so too, or relocated to s1/
        val owner = kmClass("app/Owner", supertype = "app/JMid").apply {
            supertypes += type("lib/Base")
            supertypes += type("lib/sub/Listener")
        }
        val classes = mapOf(
            "lib/Base" to kmClass("lib/Base", null, "base"),
            "s1/Base" to kmClass("lib/Base", null, "base"),
            "lib/sub/Listener" to kmClass("lib/sub/Listener", null, "original"),
            "s2/Listener" to kmClass("lib/sub/Listener", null, "relocated"),
            "s3/Listener" to kmClass("lib/sub/Listener", null, "third")
        )

        // when
        val overrides = listOf("lib/Base", "s1/Base").flatMap { baseName ->
            val ownerClassFile = classFile("app/Owner", "app/JMid", baseName, "lib/sub/Listener")
            listOf("s3/Listener", "s2/Listener", "lib/sub/Listener").flatMap { implemented ->
                listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
                    val resolver = overrideResolver(
                        classes = classes,
                        classFiles = mapOf("app/Owner" to classFile),
                        unloadableClassFiles = mapOf(
                            "app/JMid" to classFile("app/JMid", listOf(), interfaces = listOf(implemented), isInterface = true)
                        )
                    )
                    listOf("base", "original", "relocated", "third").map {
                        resolver.isOverride(OverrideResolver.Owner(owner), function(it))
                    }
                }
            }
        }

        // then
        // the class file of the owner, telling no relocation, names the original lib/sub/Listener, which is then the owner's own,
        // while the Java interface links the copy it names, s3/Listener or s2/Listener, another class, whose members the owner
        // implements too, as kotlinc and the JVM do
        val expected = listOf(
            listOf(true, true, false, true),
            listOf(true, true, true, false),
            listOf(true, true, false, false)
        ).flatMap { List(2) { _ -> it } }
        assert(overrides == expected + expected)
    }

    @Test
    fun `should tell copy of metadata class Java supertype finds by its own name from one relocated by class file of owner`() {
        // given
        // like a library whose lib/sub/ is relocated to lib/, onto the name of lib/, itself relocated to lib/old/,
        // next to the original lib/X, found by its own name, which a Java interface of the app, a supertype before it, implements,
        // and which the relocation would translate back to lib/sub/X, the name of a class relocated to lib/X, found there
        val owner = kmClass("app/Owner", supertype = "app/JMid").apply {
            supertypes += type("lib/X")
            supertypes += type("lib/sub/Y")
        }
        val classes = mapOf(
            "lib/X" to kmClass("lib/X", null, "original"),
            "lib/old/X" to kmClass("lib/X", null, "relocated"),
            "lib/Y" to kmClass("lib/sub/Y", null, "y")
        )

        // when
        val overrides = listOf("app/Owner", "shaded/app/Owner").flatMap { ownerName ->
            listOf(listOf("lib/X"), listOf("lib/X", "lib/Y")).map { implemented ->
                val resolver = overrideResolver(
                    classes = classes,
                    classFiles = mapOf(ownerName to classFile(ownerName, "app/JMid", "lib/old/X", "lib/Y")),
                    unloadableClassFiles = mapOf(
                        "app/JMid" to classFile("app/JMid", listOf(), interfaces = implemented, isInterface = true)
                    )
                )
                listOf("original", "relocated", "y").map { resolver.isOverride(OverrideResolver.Owner(owner, ownerName), function(it)) }
            }
        }

        // then
        // the class file of the owner names lib/X relocated to lib/old/X, the owner's own, while the Java interface links
        // the original lib/X, not translated back to lib/sub/X, another class, whose members the owner implements too,
        // as kotlinc, finding lib/X by its metadata name, and the JVM, do
        assert(overrides == List(4) { listOf(true, true, true) })
    }

    @Test
    fun `should take nested class inherited through Java supertype of prefix relocated owner by the name the Java class refers to it by`() {
        // given
        // like an app relocated by the prefix shaded/, with lib/sub/ relocated alike, and lib/ to s1/, the class file complete,
        // its Java interface implementing a class by its JVM name: one which names itself so, s1/sub/Listener.Callback,
        // or another copy of lib/sub/Listener.Callback, in s2/, next to the one in shaded/lib/sub/
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/sub/Listener")
            supertypes += type("app/JMid")
        }
        val ownerClassFile = classFile("shaded/app/Owner", "s1/Base", "shaded/lib/sub/Listener", "shaded/app/JMid")
        val classes = mapOf(
            "s1/Base" to kmClass("lib/Base", null, "base"),
            "shaded/lib/sub/Listener" to kmClass("lib/sub/Listener", null, "listen"),
            "shaded/lib/sub/Listener.Callback" to kmClass("lib/sub/Listener.Callback", null, "shadedCall"),
            "s1/sub/Listener" to kmClass("s1/sub/Listener", null, "declared"),
            "s1/sub/Listener.Callback" to kmClass("s1/sub/Listener.Callback", null, "onCall"),
            "shaded/s1/sub/Listener.Callback" to kmClass("lib/sub/Listener.Callback", null, "guessedCall"),
            "s2/Listener.Callback" to kmClass("lib/sub/Listener.Callback", null, "s2Call")
        )

        // when
        val overrides = listOf("s1/sub/Listener\$Callback" to "onCall", "s2/Listener\$Callback" to "s2Call").flatMap { (implemented, member) ->
            listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
                val resolver = overrideResolver(
                    classes = classes,
                    classFiles = mapOf("shaded/app/Owner" to classFile),
                    unloadableClassFiles = mapOf(
                        "shaded/app/JMid" to classFile("shaded/app/JMid", listOf(), interfaces = listOf(implemented), isInterface = true)
                    )
                )
                val relocatedOwner = OverrideResolver.Owner(owner, "shaded/app/Owner")
                listOf(member, "shadedCall", "guessedCall").map { resolver.isOverride(relocatedOwner, function(it)) }
            }
        }

        // then
        // the JVM links the class the Java interface names, which neither the relocation of the owner, nor its prefix, tells otherwise
        assert(overrides == List(4) { listOf(true, false, false) })
    }

    /**
     * The class files of `app/Owner` implementing the [interfaces], the index of the second one malformed, see [withSupertypeIndexes],
     * each as it is, which ASM parses, but for the index out of the constant pool, and too new to be parsed.
     */
    private fun withMalformedSecondInterface(vararg interfaces: String): List<ByteArray> {
        val ownerClassFile = classFile("app/Owner", *interfaces)
        return listOf(0, 0xFFFF, utf8IndexOfName(ownerClassFile)).flatMap { index ->
            val malformed = withSupertypeIndexes(ownerClassFile, interfaces = mapOf(1 to index))
            listOf(malformed, tooNew(malformed))
        }
    }

    @Test
    fun `should not take another class of subpackage of relocated package for supertype left out when its class file has malformed supertype index`() {
        // given
        // like a library split by shading, lib/Base relocated to s1/, and lib/sub/Listener to s2/,
        // the index of the second interface malformed, next to an unrelated class in the subpackage of s1/
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/sub/Listener") }
        val ownerClassFiles = withMalformedSecondInterface("s1/Base", "s2/Listener")

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                    "lib/sub/Listener" to kmClass("lib/sub/Listener", null, "original"),
                    "s1/sub/Listener" to kmClass("s1/sub/Listener", null, "unrelated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocatedBase")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("unrelated"))
            )
        }

        // then
        // s1/Base, the only supertype left, tells lib/ relocated to s1/, but the class of s1/sub/ is not the lib/sub/Listener left out,
        // as its own metadata names it s1/sub/Listener, so that the supertype is looked up by its metadata name
        assert(overrides == List(6) { listOf(true, true, false) })
    }

    @Test
    fun `should not take another class of subpackage of relocated package for supertype which the class file does not tell`() {
        // given
        // like above, lib/sub/Base relocated to s1/, and lib/Listener to s2/, the class file complete,
        // but with an interface added by a bytecode tool, of the simple name of lib/sub/Base, so that neither is paired with it
        val owner = kmClass("app/Owner", supertype = "lib/sub/Base").apply { supertypes += type("lib/Listener") }
        val resolver = overrideResolver(
            classes = mapOf(
                "s2/Listener" to kmClass("lib/Listener", null, "relocatedListener"),
                "lib/sub/Base" to kmClass("lib/sub/Base", null, "original"),
                "s2/sub/Base" to kmClass("s2/sub/Base", null, "unrelated")
            ),
            classFiles = mapOf("app/Owner" to classFile("app/Owner", "s1/Base", "s2/Listener", "tool/Base"))
        )

        // when
        val overrides = listOf(
            resolver.isOverride(OverrideResolver.Owner(owner), function("relocatedListener")),
            resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
            resolver.isOverride(OverrideResolver.Owner(owner), function("unrelated"))
        )

        // then
        // s2/Listener tells lib/ relocated to s2/, but the class of s2/sub/ is not lib/sub/Base, as its own metadata tells
        assert(overrides == listOf(true, true, false))
    }

    @Test
    fun `should find supertype relocated twice in subpackage of relocated package when its class file has malformed supertype index`() {
        // given
        // like a library bundling its own relocated copy of another one, lib/internal/okio/Sink, whose metadata still names it okio/Sink,
        // which the owner, compiled against the library, names as the library does, the app then shading lib/ to app/shaded/lib/,
        // the index of the second interface malformed
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/internal/okio/Sink") }
        val ownerClassFiles = withMalformedSecondInterface("app/shaded/lib/Base", "app/shaded/lib/internal/okio/Sink")

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "app/shaded/lib/Base" to kmClass("lib/Base", null, "base"),
                    "app/shaded/lib/internal/okio/Sink" to kmClass("okio/Sink", null, "write")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("base")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("write"))
            )
        }

        // then
        // the class found in the subpackage of the relocated package is not declared there, by the name it is found by,
        // so that it is not told to be another class than the supertype left out
        assert(overrides == List(6) { listOf(true, true) })
    }

    @Test
    fun `should find supertypes relocated twice in subpackages of relocated package which the class file does not tell`() {
        // given
        // like above, lib/a/Sink and lib/b/Sink, the relocated copies of okio/Sink and of okio2/Sink, of the same simple name,
        // so that the complete class file pairs neither by its simple name
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/a/Sink")
            supertypes += type("lib/b/Sink")
        }
        val ownerClassFile = classFile("app/Owner", "app/shaded/lib/Base", "app/shaded/lib/a/Sink", "app/shaded/lib/b/Sink")

        // when
        val overrides = listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "app/shaded/lib/Base" to kmClass("lib/Base", null, "base"),
                    "app/shaded/lib/a/Sink" to kmClass("okio/Sink", null, "writeA"),
                    "app/shaded/lib/b/Sink" to kmClass("okio2/Sink", null, "writeB")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("base")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("writeA")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("writeB"))
            )
        }

        // then
        assert(overrides == List(2) { listOf(true, true, true) })
    }

    @Test
    fun `should find supertype left out relocated with relocated owner next to another class of subpackage of relocated package`() {
        // given
        // the owner relocated by the prefix shaded/, with lib/sub/Listener, while lib/Base is relocated to s1/,
        // the index of the second interface malformed, next to an unrelated class in the subpackage of s1/
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/sub/Listener") }
        val ownerClassFile = classFile("shaded/app/Owner", "s1/Base", "shaded/lib/sub/Listener")
        val ownerClassFiles = listOf(0, 0xFFFF, utf8IndexOfName(ownerClassFile)).flatMap { index ->
            val malformed = withSupertypeIndexes(ownerClassFile, interfaces = mapOf(1 to index))
            listOf(malformed, tooNew(malformed))
        }

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                    "shaded/lib/sub/Listener" to kmClass("lib/sub/Listener", null, "relocated"),
                    "s1/sub/Listener" to kmClass("s1/sub/Listener", null, "unrelated")
                ),
                classFiles = mapOf("shaded/app/Owner" to classFile)
            )
            val relocatedOwner = OverrideResolver.Owner(owner, "shaded/app/Owner")
            listOf(
                resolver.isOverride(relocatedOwner, function("relocatedBase")),
                resolver.isOverride(relocatedOwner, function("relocated")),
                resolver.isOverride(relocatedOwner, function("unrelated"))
            )
        }

        // then
        // the class of s1/sub/ is another class, so that the supertype is looked up by the prefix of the owner, as if lib/ told nothing
        assert(overrides == List(6) { listOf(true, true, false) })
    }

    @Test
    fun `should tell override of another class of subpackage of relocated package inherited through Java supertype next to supertype left out`() {
        // given
        // like above, lib/Base relocated to s1/, the index of lib/sub/Listener malformed, and the class declared in s1/sub/,
        // which the owner does inherit from, through a Java interface of the app, which cannot be loaded, naming it by its JVM name
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/sub/Listener")
            supertypes += type("app/JMid")
        }
        val ownerClassFiles = withMalformedSecondInterface("s1/Base", "s2/Listener", "app/JMid")
        val javaMid = classFile("app/JMid", listOf(), interfaces = listOf("s1/sub/Listener"), isInterface = true)

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                    "s1/sub/Listener" to kmClass("s1/sub/Listener", null, "declared")
                ),
                classFiles = mapOf("app/Owner" to classFile),
                unloadableClassFiles = mapOf("app/JMid" to javaMid)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocatedBase")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("declared"))
            )
        }

        // then
        // the class declared in s1/sub/ is not named lib/sub/Listener back, the name of the supertype left out, which it is not
        assert(overrides == List(6) { listOf(true, true) })
    }

    @Test
    fun `should tell override of nested class of another class of subpackage of relocated package inherited through Java supertype of relocated owner`() {
        // given
        // like above, the owner relocated by the prefix shaded/, with its Java interface, which implements a nested class
        // of the class declared in s1/sub/, which the relocation of the owner alone would look up in shaded/lib/sub/
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/sub/Listener")
            supertypes += type("app/JMid")
        }
        val ownerClassFile = classFile("shaded/app/Owner", "s1/Base", "s2/Listener", "shaded/app/JMid")
        val ownerClassFiles = listOf(0, 0xFFFF, utf8IndexOfName(ownerClassFile)).flatMap { index ->
            val malformed = withSupertypeIndexes(ownerClassFile, interfaces = mapOf(1 to index))
            listOf(malformed, tooNew(malformed))
        }
        val javaMid = classFile("shaded/app/JMid", listOf(), interfaces = listOf("s1/sub/Listener\$Callback"), isInterface = true)

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                    "s1/sub/Listener" to kmClass("s1/sub/Listener", null, "declared"),
                    "s1/sub/Listener.Callback" to kmClass("s1/sub/Listener.Callback", null, "onCall")
                ),
                classFiles = mapOf("shaded/app/Owner" to classFile),
                unloadableClassFiles = mapOf("shaded/app/JMid" to javaMid)
            )
            val relocatedOwner = OverrideResolver.Owner(owner, "shaded/app/Owner")
            listOf(
                resolver.isOverride(relocatedOwner, function("relocatedBase")),
                resolver.isOverride(relocatedOwner, function("onCall"))
            )
        }

        // then
        // the nested class of the class declared in s1/sub/ is not relocated with the supertype left out either
        assert(overrides == List(6) { listOf(true, true) })
    }

    @Test
    fun `should tell override of nested class of subpackage of relocated package inherited through Java supertype when the subpackage is relocated elsewhere`() {
        // given
        // like a library split by shading, lib/Base relocated to s1/, and lib/sub/Listener to s2/, the class file complete,
        // the Java interface of the owner, relocated or not, implementing a nested class of the class declared in s1/sub/,
        // which is not the relocated lib/sub/Listener.Callback, as lib/sub/ is relocated to s2/, not with lib/ to s1/
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/sub/Listener")
            supertypes += type("app/JMid")
        }
        val owners = listOf("app/Owner" to "app/JMid", "shaded/app/Owner" to "shaded/app/JMid")

        // when
        val overrides = owners.flatMap { (ownerName, javaMidName) ->
            val ownerClassFile = classFile(ownerName, "s1/Base", "s2/Listener", javaMidName)
            listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
                val resolver = overrideResolver(
                    classes = mapOf(
                        "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                        "s2/Listener" to kmClass("lib/sub/Listener", null, "relocatedListener"),
                        "s1/sub/Listener" to kmClass("s1/sub/Listener", null, "declared"),
                        "s1/sub/Listener.Callback" to kmClass("s1/sub/Listener.Callback", null, "onCall"),
                        "lib/sub/Listener.Callback" to kmClass("lib/sub/Listener.Callback", null, "originalCall")
                    ),
                    classFiles = mapOf(ownerName to classFile),
                    unloadableClassFiles = mapOf(
                        javaMidName to classFile(javaMidName, listOf(), interfaces = listOf("s1/sub/Listener\$Callback"), isInterface = true)
                    )
                )
                listOf("relocatedBase", "relocatedListener", "onCall", "originalCall").map {
                    resolver.isOverride(OverrideResolver.Owner(owner, ownerName), function(it))
                }
            }
        }

        // then
        // s1/sub/Listener$Callback is not named lib/sub/Listener.Callback back, which is found in s2/, not in s1/sub/
        assert(overrides == List(4) { listOf(true, true, true, false) })
    }

    @Test
    fun `should tell override of nested class of supertype left out inherited through Java supertype by its JVM name`() {
        // given
        // like above, the index of lib/Listener malformed, the class declared in s1/sub/, the owner not relocated,
        // its Java interface implementing the nested class of a copy of lib/sub/Listener relocated to shaded/lib/sub/,
        // which the class file of the owner tells nothing of, while the relocation of lib/ to s1/ only guesses s1/sub/
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/sub/Listener")
            supertypes += type("app/JMid")
        }
        val ownerClassFiles = withMalformedSecondInterface("s1/Base", "s2/Listener", "app/JMid")
        val javaMid = classFile("app/JMid", listOf(), interfaces = listOf("shaded/lib/sub/Listener\$Callback"), isInterface = true)

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                    "s1/sub/Listener" to kmClass("s1/sub/Listener", null, "declared"),
                    "s1/sub/Listener.Callback" to kmClass("s1/sub/Listener.Callback", null, "onCall"),
                    "shaded/lib/sub/Listener.Callback" to kmClass("lib/sub/Listener.Callback", null, "shadedCall")
                ),
                classFiles = mapOf("app/Owner" to classFile),
                unloadableClassFiles = mapOf("app/JMid" to javaMid)
            )
            listOf("relocatedBase", "onCall", "shadedCall").map { resolver.isOverride(OverrideResolver.Owner(owner), function(it)) }
        }

        // then
        // the class the Java interface names is the one inherited, not the nested class of the class declared in s1/sub/
        assert(overrides == List(6) { listOf(true, false, true) })
    }

    @Test
    fun `should tell override of outer and sibling classes of nested class of subpackage of relocated package inherited through Java supertype of relocated owner`() {
        // given
        // like above, the supertype left out nested, lib/sub/Outer.Inner, while the Java interface implements the outer class,
        // or another class nested in it, declared in s1/sub/, which the relocation of the owner alone would look up in shaded/lib/sub/
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/sub/Outer.Inner")
            supertypes += type("app/JMid")
        }
        val ownerClassFile = classFile("shaded/app/Owner", "s1/Base", "s2/Outer\$Inner", "shaded/app/JMid")
        val ownerClassFiles = listOf(0, 0xFFFF, utf8IndexOfName(ownerClassFile)).flatMap { index ->
            val malformed = withSupertypeIndexes(ownerClassFile, interfaces = mapOf(1 to index))
            listOf(malformed, tooNew(malformed))
        }

        // when
        val overrides = ownerClassFiles.map { classFile ->
            listOf("s1/sub/Outer" to "outer", "s1/sub/Outer\$Other" to "other").map { (implemented, member) ->
                val resolver = overrideResolver(
                    classes = mapOf(
                        "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                        "s1/sub/Outer" to kmClass("s1/sub/Outer", null, "outer"),
                        "s1/sub/Outer.Inner" to kmClass("s1/sub/Outer.Inner", null, "inner"),
                        "s1/sub/Outer.Other" to kmClass("s1/sub/Outer.Other", null, "other")
                    ),
                    classFiles = mapOf("shaded/app/Owner" to classFile),
                    unloadableClassFiles = mapOf(
                        "shaded/app/JMid" to classFile("shaded/app/JMid", listOf(), interfaces = listOf(implemented), isInterface = true)
                    )
                )
                resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), function(member))
            }
        }

        // then
        // the classes of the top-level class declared in s1/sub/ are not relocated with the supertype left out
        assert(overrides == List(6) { listOf(true, true) })
    }

    @Test
    fun `should find supertype in subpackage of relocated package which the class file names when the class there names itself so`() {
        // given
        // like a package renamed, old/ to renamed/, the class file complete, but with an interface added by a bytecode tool,
        // of the simple name of old/sub/Base, so that it is not paired, while the classes found name themselves by their JVM names
        val owner = kmClass("app/Owner", supertype = "old/sub/Base").apply { supertypes += type("old/Listener") }
        val ownerClassFile = classFile("app/Owner", "renamed/sub/Base", "renamed/Listener", "tool/Base")

        // when
        val overrides = listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "renamed/sub/Base" to kmClass("renamed/sub/Base", null, "base"),
                    "renamed/Listener" to kmClass("renamed/Listener", null, "listen")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("base")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("listen"))
            )
        }

        // then
        // renamed/sub/Base, which the class file names as a direct supertype, is no other class than the supertype
        assert(overrides == List(2) { listOf(true, true) })
    }

    @Test
    fun `should find supertypes of renamed package when the interface added by bytecode tool is left out`() {
        // given
        // like a package renamed, old/ to renamed/, with an interface added by a bytecode tool, tool/Base, whose index is malformed,
        // so that the class file names more supertypes than the metadata, one of which is not a supertype of the metadata,
        // while both renamed/sub/Base and renamed/Listener are relocated from old/ alike
        val owner = kmClass("app/Owner", supertype = "old/sub/Base").apply { supertypes += type("old/Listener") }
        val ownerClassFile = classFile("app/Owner", "renamed/sub/Base", "renamed/Listener", "tool/Base")
        val ownerClassFiles = listOf(0, 0xFFFF, utf8IndexOfName(ownerClassFile)).flatMap { index ->
            val malformed = withSupertypeIndexes(ownerClassFile, interfaces = mapOf(2 to index))
            listOf(malformed, tooNew(malformed))
        }

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "renamed/sub/Base" to kmClass("renamed/sub/Base", null, "base"),
                    "renamed/Listener" to kmClass("renamed/Listener", null, "listen"),
                    "tool/Base" to kmClass("tool/Base", null, "tool")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf("base", "listen", "tool").map { resolver.isOverride(OverrideResolver.Owner(owner), function(it)) }
        }

        // then
        // the supertypes named are paired by the one relocation of old/ to renamed/ they agree on, so the one left out is the extra one
        assert(overrides == List(6) { listOf(true, true, false) })
    }

    @Test
    fun `should find supertype of subpackage relocated with prefix of relocated owner next to its package relocated elsewhere`() {
        // given
        // like an app relocated by the prefix shaded/, with lib/sub/ relocated alike, to shaded/lib/sub/, while lib/ is relocated to s1/,
        // next to no class, or a Java class, in s1/sub/, where the relocation of lib/ to s1/ alone would look lib/sub/Listener up
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/sub/Listener") }
        val ownerClassFile = classFile("shaded/app/Owner", "s1/Base", "shaded/lib/sub/Listener")
        val decoys = listOf(
            emptyMap(),
            mapOf("s1/sub/Listener" to classFile("s1/sub/Listener", listOf("decoy()V"), isInterface = true))
        )

        // when
        val overrides = decoys.flatMap { decoy ->
            listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
                val resolver = overrideResolver(
                    classes = mapOf(
                        "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                        "shaded/lib/sub/Listener" to kmClass("lib/sub/Listener", null, "relocatedListener")
                    ),
                    classFiles = mapOf("shaded/app/Owner" to classFile),
                    unloadableClassFiles = decoy
                )
                listOf("relocatedBase", "relocatedListener", "decoy").map {
                    resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), function(it))
                }
            }
        }

        // then
        // the class file names shaded/lib/sub/Listener, which the prefix of the owner tells, rather than s1/sub/Listener
        assert(overrides == List(4) { listOf(true, true, false) })
    }

    @Test
    fun `should find supertype relocated with prefix of relocated owner next to another supertype of its package relocated elsewhere`() {
        // given
        // like an app relocated by the prefix shaded/, with lib/ relocated alike, to shaded/lib/, but for lib/Base, relocated to s1/,
        // which tells lib/ relocated to s1/, next to no class, a Kotlin class of the metadata name lib/Listener, or a Java class,
        // in s1/Listener, where the relocation of lib/ to s1/ alone would look lib/Listener up
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/Listener") }
        val ownerClassFile = classFile("shaded/app/Owner", "s1/Base", "shaded/lib/Listener")
        val decoys = listOf(
            emptyMap<String, KmClass>() to emptyMap(),
            mapOf("s1/Listener" to kmClass("lib/Listener", null, "decoy")) to emptyMap(),
            emptyMap<String, KmClass>() to mapOf("s1/Listener" to classFile("s1/Listener", listOf("decoy()V"), isInterface = true))
        )

        // when
        val overrides = decoys.flatMap { (kotlinDecoy, javaDecoy) ->
            listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
                val resolver = overrideResolver(
                    classes = mapOf(
                        "s1/Base" to kmClass("lib/Base", null, "base"),
                        "shaded/lib/Listener" to kmClass("lib/Listener", null, "listen")
                    ) + kotlinDecoy,
                    classFiles = mapOf("shaded/app/Owner" to classFile),
                    unloadableClassFiles = javaDecoy
                )
                listOf("base", "listen", "decoy").map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), function(it)) }
            }
        }

        // then
        // the class file names shaded/lib/Listener, which the prefix of the owner tells, rather than s1/Listener
        assert(overrides == List(6) { listOf(true, true, false) })
    }

    @Test
    fun `should not take another class of subpackage of package of relocated owner for supertype left out`() {
        // given
        // like a library split by shading, lib/Impl relocated to s1/, with lib/Base, and lib/sub/Listener to s2/,
        // whose index is malformed, next to an unrelated class in s1/sub/, where the relocation of the owner alone looks it up
        val owners = listOf(
            kmClass("lib/Impl", supertype = "lib/Base").apply { supertypes += type("lib/sub/Listener") } to
                classFile("s1/Impl", "s1/Base", "s2/Listener"),
            kmClass("lib/Impl", supertype = "lib/sub/Listener") to classFile("s1/Impl", "s2/Listener")
        )

        // when
        val overrides = owners.flatMap { (owner, ownerClassFile) ->
            val position = ownerClassFile.let { ClassReader(it).interfaces.size - 1 }
            listOf(0, 0xFFFF, utf8IndexOfName(ownerClassFile)).flatMap { index ->
                val malformed = withSupertypeIndexes(ownerClassFile, interfaces = mapOf(position to index))
                listOf(malformed, tooNew(malformed))
            }.map { classFile ->
                val resolver = overrideResolver(
                    classes = mapOf(
                        "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                        "s1/sub/Listener" to kmClass("s1/sub/Listener", null, "declared"),
                        "lib/sub/Listener" to kmClass("lib/sub/Listener", null, "original")
                    ),
                    classFiles = mapOf("s1/Impl" to classFile)
                )
                listOf("declared", "original").map { resolver.isOverride(OverrideResolver.Owner(owner, "s1/Impl"), function(it)) }
            }
        }

        // then
        // like next to a package relocated by the class file, the supertype is looked up by its metadata name instead
        assert(overrides == List(12) { listOf(false, true) })
    }

    @Test
    fun `should find supertypes of package relocated to two packages by the names the class file refers to them by`() {
        // given
        // like a library split by shading, lib/Base relocated to s1/, and lib/Listener of the same package to s2/,
        // the original library on the classpath as well
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/Listener") }
        val ownerClassFile = classFile("app/Owner", "s1/Base", "s2/Listener")

        // when
        val overrides = listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                    "s2/Listener" to kmClass("lib/Listener", null, "relocatedListener"),
                    "lib/Base" to kmClass("lib/Base", null, "originalBase"),
                    "lib/Listener" to kmClass("lib/Listener", null, "originalListener")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf("relocatedBase", "relocatedListener", "originalBase", "originalListener").map {
                resolver.isOverride(OverrideResolver.Owner(owner), function(it))
            }
        }

        // then
        // the package is told relocated to neither, but each class the class file names is
        assert(overrides == List(2) { listOf(true, true, false, false) })
    }

    @Test
    fun `should find supertypes of package relocated to two packages of interface whose class file has no superclass`() {
        // given
        // like above, lib/Base relocated to s1/, and lib/Listener to s2/, of an interface owner, the superclass index 0,
        // which is java/lang/Object of any interface
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/Listener")
            kind = ClassKind.INTERFACE
        }
        val ownerClassFile = withSupertypeIndexes(
            classFile("app/Owner", listOf(), interfaces = listOf("s1/Base", "s2/Listener"), isInterface = true), superclass = 0
        )

        // when
        val overrides = listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                    "s2/Listener" to kmClass("lib/Listener", null, "relocatedListener")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf("relocatedBase", "relocatedListener").map { resolver.isOverride(OverrideResolver.Owner(owner), function(it)) }
        }

        // then
        assert(overrides == List(2) { listOf(true, true) })
    }

    @Test
    fun `should find relocated supertype paired by its simple name next to supertype of its package left out`() {
        // given
        // like a package renamed, old/ to renamed/, the index of renamed/Extra malformed, which might be relocated to another package,
        // so that old/ is not told relocated as a whole, while old/Listener is paired with renamed/Listener all the same
        val owner = kmClass("app/Owner", supertype = "old/sub/Base").apply {
            supertypes += type("old/Listener")
            supertypes += type("old/Extra")
        }
        val ownerClassFile = classFile("app/Owner", "renamed/sub/Base", "renamed/Listener", "renamed/Extra")
        val ownerClassFiles = listOf(0, 0xFFFF, utf8IndexOfName(ownerClassFile)).flatMap { index ->
            val malformed = withSupertypeIndexes(ownerClassFile, interfaces = mapOf(2 to index))
            listOf(malformed, tooNew(malformed))
        }

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "renamed/sub/Base" to kmClass("renamed/sub/Base", null, "base"),
                    "renamed/Listener" to kmClass("renamed/Listener", null, "listen"),
                    "old/Listener" to kmClass("old/Listener", null, "original")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf("base", "listen", "original").map { resolver.isOverride(OverrideResolver.Owner(owner), function(it)) }
        }

        // then
        // the class file names renamed/Listener as a direct supertype, which only old/Listener can be of the supertypes of the metadata
        assert(overrides == List(6) { listOf(true, true, false) })
    }

    @Test
    fun `should not take another class of subpackage of relocated package which owner names as its supertype too for supertype left out`() {
        // given
        // like a library split by shading, lib/Base relocated to s1/, and lib/sub/Listener to s2/, the index of the second interface malformed,
        // while the owner implements the class declared in s1/sub/ too, which its class file names by its metadata name
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply {
            supertypes += type("lib/sub/Listener")
            supertypes += type("s1/sub/Listener")
        }
        val ownerClassFiles = withMalformedSecondInterface("s1/Base", "s2/Listener", "s1/sub/Listener")

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "s1/Base" to kmClass("lib/Base", null, "relocatedBase"),
                    "lib/sub/Listener" to kmClass("lib/sub/Listener", null, "original"),
                    "s1/sub/Listener" to kmClass("s1/sub/Listener", null, "declared")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocatedBase")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("declared"))
            )
        }

        // then
        // the class file names s1/sub/Listener as the metadata does, not as the supertype left out relocated there,
        // so that the supertype is still looked up by its metadata name
        assert(overrides == List(6) { listOf(true, true, true) })
    }

    @Test
    fun `should find supertype left out in subpackage of relocated package when its class file has malformed supertype index`() {
        // given
        // like an app shading its dependencies, lib/ with its subpackages relocated to app/shaded/lib/, the index of the second interface malformed
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/sub/Listener") }
        val ownerClassFiles = withMalformedSecondInterface("app/shaded/lib/Base", "app/shaded/lib/sub/Listener")

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "app/shaded/lib/Base" to kmClass("lib/Base", null, "relocatedBase"),
                    "lib/sub/Listener" to kmClass("lib/sub/Listener", null, "original"),
                    "app/shaded/lib/sub/Listener" to kmClass("lib/sub/Listener", null, "relocated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocatedBase")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocated"))
            )
        }

        // then
        // the class found in the subpackage of the relocated package is the lib/sub/Listener left out, as its own metadata tells
        assert(overrides == List(6) { listOf(true, false, true) })
    }

    @Test
    fun `should pair supertype of owner next to one of enclosing package left out when its class file has malformed supertype index`() {
        // given
        // like above, the index of the first interface malformed: lib/sub/ relocated to s2/ tells nothing of lib/ enclosing it
        val owner = kmClass("app/Owner", supertype = "lib/Base").apply { supertypes += type("lib/sub/Listener") }
        val ownerClassFiles = withMalformedSupertypeIndexes(classFile("app/Owner", "s1/Base", "s2/Listener"))

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/Base" to kmClass("lib/Base", null, "originalBase"),
                    "lib/sub/Listener" to kmClass("lib/sub/Listener", null, "original"),
                    "s2/Listener" to kmClass("lib/sub/Listener", null, "relocated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("originalBase")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocated"))
            )
        }

        // then
        assert(overrides == List(6) { listOf(true, false, true) })
    }

    @Test
    fun `should pair supertype of owner next to JDK class of its simple name`() {
        // given
        // like an app shading its dependencies, implementing kotlin/collections/MutableList, which is java/util/List for the JVM,
        // and lib/List, of the same simple name, relocated
        val owner = kmClass("app/Owner", supertype = "lib/List").apply { supertypes += type("kotlin/collections/MutableList") }
        val ownerClassFile = classFile("app/Owner", "app/shaded/lib/List", "java/util/List")

        // when
        val overrides = listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/List" to kmClass("lib/List", null, "original"),
                    "app/shaded/lib/List" to kmClass("lib/List", null, "relocated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocated"))
            )
        }

        // then
        // java/util/List, which no class is relocated to, is not another candidate for the relocated lib/List
        assert(overrides == List(2) { listOf(false, true) })
    }

    @Test
    fun `should pair supertype of owner next to built-in supertype of its simple name of the standard library`() {
        // given
        // like above, implementing kotlin/Function1, which is kotlin/jvm/functions/Function1 for the JVM, and lib/Function1, relocated
        val owner = kmClass("app/Owner", supertype = "lib/Function1").apply { supertypes += type("kotlin/Function1") }
        val ownerClassFile = classFile("app/Owner", "app/shaded/lib/Function1", "kotlin/jvm/functions/Function1")

        // when
        val overrides = listOf(ownerClassFile, tooNew(ownerClassFile)).map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/Function1" to kmClass("lib/Function1", null, "original"),
                    "app/shaded/lib/Function1" to kmClass("lib/Function1", null, "relocated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocated"))
            )
        }

        // then
        assert(overrides == List(2) { listOf(false, true) })
    }

    @Test
    fun `should not take class file of no superclass flagged as module for Java class which cannot be loaded`() {
        // given
        // the access flags of a module descriptor, and the superclass index 0, of a class which is not named module-info,
        // in a class file ASM can parse, and in one it cannot
        val classFile = withSupertypeIndexes(annotatedClassFile("lib/Mid"), superclass = 0, access = Opcodes.ACC_MODULE)

        // when
        val supertypes = listOf(classFile, tooNew(classFile)).map {
            overrideResolver(unloadableClassFiles = mapOf("lib/Mid" to it)).unloadableJavaSupertypeNames("lib/Mid")
        }

        // then
        // only the module descriptor has no superclass, so the one of this class is left out, and the class stays unknown
        assert(supertypes == List(2) { emptyList<String>() })
    }

    @Test
    fun `should pair supertype of interface by its simple name when its class file has malformed superclass index`() {
        // given
        // like an app shading its dependencies, the interface extending lib/Listener,
        // its superclass index malformed, which is the one of java/lang/Object in the class file of any interface
        val owner = kmClass("app/Owner", supertype = "lib/Listener").apply { kind = ClassKind.INTERFACE }
        val ownerClassFiles = withMalformedSupertypeIndexes(
            classFile("app/Owner", listOf(), interfaces = listOf("app/shaded/lib/Listener"), isInterface = true),
            ofInterface = false
        )

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/Listener" to kmClass("lib/Listener", null, "original"),
                    "app/shaded/lib/Listener" to kmClass("lib/Listener", null, "relocated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("original")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("relocated"))
            )
        }

        // then
        // the superclass left out is of no supertype of the metadata, so that every interface is known
        assert(overrides == List(6) { listOf(false, true) })
    }

    @Test
    fun `should not pair supertype of class with interface of its simple name when its class file has malformed superclass index`() {
        // given
        // unlike above, the superclass left out of a class might be the relocated lib/Marker,
        // next to an interface added by a bytecode tool, of its simple name
        val owner = kmClass("app/Owner", supertype = "lib/Marker")
        val ownerClassFiles = withMalformedSupertypeIndexes(
            classFile("app/Owner", listOf(), superName = "s/lib/Marker", interfaces = listOf("tool/Marker")),
            ofInterface = false
        )

        // when
        val overrides = ownerClassFiles.map { classFile ->
            val resolver = overrideResolver(
                classes = mapOf(
                    "lib/Marker" to kmClass("lib/Marker", null, "mark"),
                    "tool/Marker" to kmClass("tool/Marker", null, "unrelated")
                ),
                classFiles = mapOf("app/Owner" to classFile)
            )
            listOf(
                resolver.isOverride(OverrideResolver.Owner(owner), function("mark")),
                resolver.isOverride(OverrideResolver.Owner(owner), function("unrelated"))
            )
        }

        // then
        assert(overrides == List(6) { listOf(true, false) })
    }

    @Test
    fun `should not take class file too new to be parsed of malformed class index for Java class which cannot be loaded`() {
        // given
        // the index of the class itself out of the constant pool, so that the class file does not tell whose it is
        val resolver = overrideResolver(
            unloadableClassFiles = mapOf("lib/Mid" to tooNew(withSupertypeIndexes(annotatedClassFile("lib/Mid"), thisClass = 0xFFFF)))
        )

        // when
        val supertypes = resolver.unloadableJavaSupertypeNames("lib/Mid")

        // then
        assert(supertypes == emptyList<String>())
    }

    @Test
    fun `should not take class file too new to be parsed whose annotations cannot be read for Java class which cannot be loaded`() {
        // given
        // the annotations of a class which might be the Kotlin metadata, as they cannot be told
        val annotated = classFile("lib/Mid", listOf(), superName = "lib/Base", interfaces = listOf("lib/Listener"), isAnnotated = true)
        // an annotation nested deeper than any annotation is, like in a malformed attribute nesting without an end
        val nested = ClassWriter(0).apply {
            visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "lib/Mid", null, "lib/Base", arrayOf("lib/Listener"))
            generateSequence(visitAnnotation("Llib/Marker;", true)) { it.visitAnnotation("nested", "Llib/Marker;") }
                .take(20)
                .toList()
                .asReversed()
                .forEach { it.visitEnd() }
            visitEnd()
        }.toByteArray()
        val classFiles = listOf(
            // an element of an unknown kind, whose size is unknown
            withAnnotationsAttribute(annotated) { end -> this[end - 3] = '?'.code.toByte() },
            // more elements than the attribute holds
            withAnnotationsAttribute(annotated) { end -> writeShort(end - 7, 2) },
            nested,
            // the attribute cut
            annotated.copyOf(annotated.size - 1)
        )

        // when
        val supertypes = (listOf(annotated) + classFiles).map { classFile ->
            overrideResolver(unloadableClassFiles = mapOf("lib/Mid" to tooNew(classFile))).unloadableJavaSupertypeNames("lib/Mid")
        }

        // then
        // the class file as it is tells a Java class, the others might be of a Kotlin class, whose JVM methods are not its members
        assert(supertypes == listOf(listOf("lib/Base", "lib/Listener")) + List(4) { emptyList<String>() })
    }

    @Test
    fun `should tell relocated Java supertype of indirect supertype next to overloads of the same shape relocated by the same package prefix`() {
        // given
        // like an app shading its dependencies, its class app/Mid implementing the relocated Java interface lib/Listener,
        // the overloads of the owner all of the same shape, so that their JVM methods cannot tell the relocation,
        // with only the shaded jar on the classpath
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event", "ext/Event")
            functions += functionTaking("on", "ext/Event", "lib/Event")
            functions += functionTaking("on", "lib/sub/Event", "ext/Event")
        }
        val resolver = overrideResolver(
            classes = mapOf("app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner",
                    listOf(
                        "on(Lapp/shaded/lib/Event;Lext/Event;)V",
                        "on(Lext/Event;Lapp/shaded/lib/Event;)V",
                        "on(Lapp/shaded/lib/sub/Event;Lext/Event;)V"
                    ),
                    superName = "app/Mid"
                ),
                "app/Mid" to classFile("app/Mid", listOf(), interfaces = listOf("app/shaded/lib/Listener"))
            ),
            unloadableClassFiles = mapOf(
                "app/shaded/lib/Listener" to classFile(
                    "app/shaded/lib/Listener", listOf("on(Lapp/shaded/lib/Event;Lext/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // lib/ is told relocated to app/shaded/lib/, by the package prefix pairing the overloads, or by the class file of app/Mid
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should not take overloads of the same shape for overrides of relocated Java supertype of indirect supertype next to the original one`() {
        // given
        // like above, with the original lib jar on the classpath as well
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event", "ext/Event")
            functions += functionTaking("on", "ext/Event", "lib/Event")
            functions += functionTaking("on", "lib/sub/Event", "ext/Event")
        }
        val resolver = overrideResolver(
            classes = mapOf("app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner",
                    listOf(
                        "on(Lapp/shaded/lib/Event;Lext/Event;)V",
                        "on(Lext/Event;Lapp/shaded/lib/Event;)V",
                        "on(Lapp/shaded/lib/sub/Event;Lext/Event;)V"
                    ),
                    superName = "app/Mid"
                ),
                "app/Mid" to classFile("app/Mid", listOf(), interfaces = listOf("app/shaded/lib/Listener"))
            ),
            unloadableClassFiles = mapOf(
                "lib/Listener" to classFile("lib/Listener", listOf("on(Llib/Event;Lext/Event;)V"), isInterface = true),
                "app/shaded/lib/Listener" to classFile(
                    "app/shaded/lib/Listener", listOf("on(Lapp/shaded/lib/Event;Lext/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM methods of the overloads, taking the relocated types, are not taken for shrunk overrides
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should tell override of relocated Java supertype of Java class of the app by the overload left of the same shape`() {
        // given
        // like an app shading its dependencies, relocating p/lib/Event to the root package, the rest of p/lib/ to p/app/shaded/p/lib/,
        // its Java class p/app/Mid, without metadata, implementing the relocated Java interface p/lib/Listener,
        // the overloads of the owner all of the same shape, the package prefix telling only the ones taking p/lib/Event
        val owner = kmClass("p/app/Owner", supertype = "p/app/Mid").apply {
            functions += functionTaking("on", "p/lib/Event", "p/ext/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/lib/sub/Event", "p/ext/Event")
        }
        val mid = classFile("p/app/Mid", listOf(), interfaces = listOf("p/app/shaded/p/lib/Listener"))
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf(
                        "on(LEvent;Lp/ext/Event;)V",
                        "on(Lp/ext/Event;LEvent;)V",
                        "on(Lp/app/shaded/p/lib/sub/Event;Lp/ext/Event;)V"
                    ),
                    superName = "p/app/Mid"
                ),
                "p/app/Mid" to mid
            ),
            unloadableClassFiles = mapOf(
                "p/app/Mid" to mid,
                "p/app/shaded/p/lib/Listener" to classFile(
                    "p/app/shaded/p/lib/Listener", listOf("on(Lp/app/shaded/p/lib/sub/Event;Lp/ext/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the only signature, and the only JVM method, of their shape left unpaired by the package prefix are paired,
        // telling p/lib/sub/ relocated to p/app/shaded/p/lib/sub/, which no supertype of metadata could tell
        assert(overrides == listOf(false, false, true))
    }

    @Test
    fun `should tell relocated Java supertype of indirect supertype by its class file when overloads of the same shape do not tell it`() {
        // given
        // like above, through the Kotlin class p/app/Mid, the package prefix pairing every overload,
        // but telling only p/lib/Event relocated to the root package, not where p/lib/Listener is, with only the shaded jar
        val owner = kmClass("p/app/Owner", supertype = "p/app/Mid").apply {
            functions += functionTaking("on", "p/lib/Event", "p/ext/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
        }
        val resolver = overrideResolver(
            classes = mapOf("p/app/Mid" to kmClass("p/app/Mid", supertype = "p/lib/Listener")),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", listOf("on(LEvent;Lp/ext/Event;)V", "on(Lp/ext/Event;LEvent;)V"), superName = "p/app/Mid"
                ),
                "p/app/Mid" to classFile("p/app/Mid", listOf(), interfaces = listOf("p/app/shaded/p/lib/Listener"))
            ),
            unloadableClassFiles = mapOf(
                "p/app/shaded/p/lib/Listener" to classFile(
                    "p/app/shaded/p/lib/Listener", listOf("on(LEvent;Lp/ext/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the supertype missing still, the class file of p/app/Mid tells p/lib/ relocated to p/app/shaded/p/lib/
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell relocation of overloads of the same shape taking also classes relocated with the owner by the package prefix`() {
        // given
        // like relocated by shading from app/ to shaded/app/, and lib/ to the root package,
        // the owner implementing the Java interface app/Listener of the app,
        // the overloads of the same shape taking both a class of the app, and one of the library
        val owner = kmClass("app/Owner", supertype = "app/Listener").apply {
            functions += functionTaking("on", "app/Event", "lib/Event")
            functions += functionTaking("on", "lib/Event", "app/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "shaded/app/Owner" to classFile(
                    "shaded/app/Owner",
                    listOf("on(Lshaded/app/Event;LEvent;)V", "on(LEvent;Lshaded/app/Event;)V"),
                    interfaces = listOf("shaded/app/Listener")
                )
            ),
            unloadableClassFiles = mapOf(
                "shaded/app/Listener" to classFile("shaded/app/Listener", listOf("on(Lshaded/app/Event;LEvent;)V"), isInterface = true),
                "app/Listener" to classFile("app/Listener", listOf("on(Lapp/Event;Llib/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), it) }

        // then
        // the relocation of the owner explains shaded/app/Event, leaving lib/ relocated to the root package to tell
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not take overload taking class of subpackage relocated to the root package for override of relocated Java supertype`() {
        // given
        // like an app shading its dependencies, relocating p/lib/sub/ to the root package, the rest of p/lib/ to p/app/shaded/p/lib/,
        // the owner implementing the relocated Java interface p/lib/JListener
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("on(Lp/ext/Event;Lp/app/shaded/p/lib/Event;)V", "on(Lp/ext/Event;LEvent;)V"),
                    interfaces = listOf("p/app/shaded/p/lib/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "p/app/shaded/p/lib/JListener" to classFile(
                    "p/app/shaded/p/lib/JListener", listOf("on(Lp/ext/Event;Lp/app/shaded/p/lib/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not take overload taking class of subpackage relocated to the root package for override of relocated Java supertype of indirect supertype`() {
        // given
        // like above, through the class p/app/Mid of the app, whose class file tells p/lib/ relocated to p/app/shaded/p/lib/
        val owner = kmClass("p/app/Owner", supertype = "p/app/Mid").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event")
        }
        val resolver = overrideResolver(
            classes = mapOf("p/app/Mid" to kmClass("p/app/Mid", supertype = "p/lib/JListener")),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("on(Lp/ext/Event;Lp/app/shaded/p/lib/Event;)V", "on(Lp/ext/Event;LEvent;)V"),
                    superName = "p/app/Mid"
                ),
                "p/app/Mid" to classFile("p/app/Mid", listOf(), interfaces = listOf("p/app/shaded/p/lib/JListener"))
            ),
            unloadableClassFiles = mapOf(
                "p/app/shaded/p/lib/JListener" to classFile(
                    "p/app/shaded/p/lib/JListener", listOf("on(Lp/ext/Event;Lp/app/shaded/p/lib/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM method the class file of p/app/Mid explains is paired first, leaving the other one paired with p/lib/sub/Event
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not read class files of supertypes for JVM method of no member paired with shrunk one of its shape`() {
        // given
        // a class which is not relocated, its supertype p/lib/Listener missing from the classpath,
        // its overload on(p/lib/Event, p/ext/Event) shrunk away, next to the JVM method of a @JvmOverloads one of the same shape
        val owner = kmClass("p/app/Owner", supertype = "p/app/Mid").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/lib/Event", "p/ext/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event", "kotlin/Int")
        }
        val classFiles = mapOf(
            "p/app/Owner" to classFile(
                "p/app/Owner",
                listOf(
                    "on(Lp/ext/Event;Lp/lib/Event;)V",
                    "on(Lp/ext/Event;Lp/lib/sub/Event;Lkotlin/Int;)V",
                    "on(Lp/ext/Event;Lp/lib/sub/Event;)V"
                ),
                superName = "p/app/Mid"
            ),
            "p/app/Mid" to classFile("p/app/Mid", listOf(), interfaces = listOf("p/lib/Listener"))
        )
        val reads = mutableListOf<String>()
        val resolver = overrideResolver(
            classes = mapOf("p/app/Mid" to kmClass("p/app/Mid", supertype = "p/lib/Listener")),
            readClassFile = { name -> reads += name; classFiles[name] }
        )

        // when
        owner.functions.forEach { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the classes paired, p/ext/Event and p/lib/sub/Event, are the ones the metadata refers to by these very names
        assert("p/app/Mid" !in reads)
    }

    @Test
    fun `should tell relocation of overloads of the same shape by the package prefix next to class they all name alike`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to the root package, with its subpackages,
        // and p/ext/ to p/app/shaded/p/ext/
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("on(Lp/app/shaded/p/ext/Event;LEvent;)V", "on(Lp/app/shaded/p/ext/Event;Lsub/Event;)V"),
                    interfaces = listOf("JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "JListener" to classFile("JListener", listOf("on(Lp/app/shaded/p/ext/Event;LEvent;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // every JVM method names p/ext/Event as p/app/shaded/p/ext/Event, whichever overload it is the one of,
        // so that the other classes are told by p/lib/ relocated to the root package alone
        assert(overrides == listOf(true, false))
    }

    /**
     * A class implementing the Java interface `p/lib/JListener`, overriding its `on(p/ext/Event, p/lib/Event)`,
     * its overload `on(p/lib/Event, p/ext/Event)` shrunk away, next to the overload `on(p/ext/Event, p/lib/sub/Event, Int)`,
     * a `@JvmOverloads` one, of the JVM-only method `on(p/ext/Event, p/lib/sub/Event)`, of the shape of the shrunk one.
     */
    private fun jvmOverloadsOwner() = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
        functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
        functions += functionTaking("on", "p/lib/Event", "p/ext/Event")
        functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event", "kotlin/Int")
    }

    @Test
    fun `should not take shrunk overload for override next to JVM method of no member of its shape`() {
        // given
        // a class which is not relocated, like its Java interface
        val owner = jvmOverloadsOwner()
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf(
                        "on(Lp/ext/Event;Lp/lib/Event;)V",
                        "on(Lp/ext/Event;Lp/lib/sub/Event;Lkotlin/Int;)V",
                        "on(Lp/ext/Event;Lp/lib/sub/Event;)V"
                    ),
                    interfaces = listOf("p/lib/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "p/lib/JListener" to classFile("p/lib/JListener", listOf("on(Lp/ext/Event;Lp/lib/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM method of no member might be the one of the overload, which is then not taken for a shrunk override
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should not take shrunk overload for override of relocated Java supertype next to JVM method of no member of its shape`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/
        val owner = jvmOverloadsOwner()
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf(
                        "on(Lp/ext/Event;Lp/app/shaded/p/lib/Event;)V",
                        "on(Lp/ext/Event;Lp/app/shaded/p/lib/sub/Event;Lkotlin/Int;)V",
                        "on(Lp/ext/Event;Lp/app/shaded/p/lib/sub/Event;)V"
                    ),
                    interfaces = listOf("p/app/shaded/p/lib/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "p/app/shaded/p/lib/JListener" to classFile(
                    "p/app/shaded/p/lib/JListener", listOf("on(Lp/ext/Event;Lp/app/shaded/p/lib/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM method of the override tells p/lib/Event relocated to p/app/shaded/p/lib/Event, and p/ext/Event not relocated,
        // so the JVM method of no member is not paired with the shrunk overload, which would relocate p/ext/ to p/app/shaded/p/lib/sub/
        assert(overrides == listOf(true, false, false))
    }

    /**
     * A class implementing the Java interface `p/lib/JListener`, overriding its `on(p/ext/Event, p/lib/Event)`,
     * its overload `on(p/lib/Event, p/ext/Event)` shrunk away, next to a JVM-only method `on(p/ext/Event, p/lib/sub/Event)`,
     * like the one of a `@JvmStatic` function of its companion object, all of the same shape,
     * as the JVM [methods] of its class file name them, the interface found by the name [listener], taking the [listenerTypes],
     * and the Kotlin [classes] they take found by their JVM names.
     */
    private fun jvmStaticOverrides(
        methods: List<String>,
        listener: String,
        listenerTypes: String,
        classes: Map<String, KmClass>
    ): List<Boolean> {
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/lib/Event", "p/ext/Event")
        }
        val resolver = overrideResolver(
            classes = classes,
            classFiles = mapOf("p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf(listener))),
            unloadableClassFiles = mapOf(listener to classFile(listener, listOf("on($listenerTypes)V"), isInterface = true))
        )
        return owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }
    }

    @Test
    fun `should not take shrunk overload for override next to JVM methods of its shape of which one is of no member`() {
        // when
        // like an app shading its dependencies, relocating p/lib/Event to the root package, the rest of p/lib/ to p/app/shaded/p/lib/
        val overrides = jvmStaticOverrides(
            methods = listOf("on(Lp/ext/Event;LEvent;)V", "on(Lp/ext/Event;Lp/app/shaded/p/lib/sub/Event;)V"),
            listener = "p/app/shaded/p/lib/JListener",
            listenerTypes = "Lp/ext/Event;LEvent;",
            classes = kotlinClasses(
                "p/ext/Event" to "p/ext/Event", "Event" to "p/lib/Event", "p/app/shaded/p/lib/sub/Event" to "p/lib/sub/Event"
            )
        )

        // then
        // neither JVM method is the one of the shrunk overload, which would name p/lib/Event as p/ext/Event,
        // the name of the Kotlin class its own metadata tells, and only one of them is the one of the override, the other one of no member
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell relocation by JVM method naming class as its supertypes tell next to JVM method of no member of its shape`() {
        // when
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, and p/ext/ to p/app/shaded/p/ext/
        val overrides = jvmStaticOverrides(
            methods = listOf(
                "on(Lp/app/shaded/p/ext/Event;Lp/app/shaded/p/lib/Event;)V",
                "on(Lp/app/shaded/p/ext/Event;Lp/app/shaded/p/lib/sub/Event;)V"
            ),
            listener = "p/app/shaded/p/lib/JListener",
            listenerTypes = "Lp/app/shaded/p/ext/Event;Lp/app/shaded/p/lib/Event;",
            classes = kotlinClasses(
                "p/app/shaded/p/ext/Event" to "p/ext/Event", "p/app/shaded/p/lib/Event" to "p/lib/Event",
                "p/app/shaded/p/lib/sub/Event" to "p/lib/sub/Event"
            )
        )

        // then
        // the JVM method naming p/app/shaded/p/lib/Event, the Kotlin class whose metadata tells p/lib/Event, is the one of the override,
        // not the other one, naming it otherwise, so that it tells p/ext/ relocated to p/app/shaded/p/ext/
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell shrunk override next to JVM method of no member of its shape when no Java member of its name takes its classes`() {
        // given
        // a class which is not relocated, the JVM method of its override on(p/ext/Event, p/lib/Event) removed
        // together with the method of the Java interface it overrides, like by R8, next to the JVM-only method of a @JvmOverloads function
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event", "kotlin/Int")
        }
        // no supertype is missing, which would call for comparing the JVM methods
        val resolver = overrideResolver(
            builtinClasses = mapOf("kotlin/Any" to kmClass("kotlin/Any")),
            loadClass = { name -> Any::class.java.takeIf { name == "java/lang/Object" } },
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("on(Lp/ext/Event;Lp/lib/sub/Event;Lkotlin/Int;)V", "on(Lp/ext/Event;Lp/lib/sub/Event;)V"),
                    interfaces = listOf("p/lib/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "p/lib/JListener" to classFile("p/lib/JListener", listOf("on(Ljava/lang/String;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // nothing calls for comparing the JVM methods of the class with the JVM signatures of its metadata,
        // so that the JVM method of no member is not told, and the member is a shrunk override, as without it
        assert(overrides == listOf(true, false))
    }

    /**
     * A class implementing a Java interface declaring only `sh(String)`, the JVM method of its override `sh(p/ext/Event, p/lib/Event)`
     * removed together with the method of the interface it overrides, like by R8, next to the `@JvmOverloads` function
     * `sh(p/ext/Event, p/lib/sub/Event, Int)`, with the JVM-only method `sh(p/ext/Event, p/lib/sub/Event)`,
     * as the JVM methods of its class file, found by the name [owner], name the [event] of `p/ext/` and the [subEvent] of `p/lib/sub/`,
     * the interface found by the name [listener], and the Kotlin [classes] by their JVM names.
     */
    private fun shrunkOverrideNextToJvmOverloads(
        owner: String,
        listener: String,
        event: String,
        subEvent: String,
        classes: Map<String, KmClass>
    ): List<Boolean> {
        val ownerClass = kmClass("p/app/Owner", supertype = listener.removePrefix("shaded/").removePrefix("p/app/shaded/")).apply {
            functions += functionTaking("sh", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/Event", "p/lib/sub/Event", "kotlin/Int")
        }
        // no supertype is missing, which would call for comparing the JVM methods
        val resolver = overrideResolver(
            builtinClasses = mapOf("kotlin/Any" to kmClass("kotlin/Any")),
            classes = classes,
            loadClass = { name -> Any::class.java.takeIf { name == "java/lang/Object" } },
            classFiles = mapOf(
                owner to classFile(
                    owner, listOf("sh(L$event;L$subEvent;Lkotlin/Int;)V", "sh(L$event;L$subEvent;)V"), interfaces = listOf(listener)
                )
            ),
            unloadableClassFiles = mapOf(listener to classFile(listener, listOf("sh(Ljava/lang/String;)V"), isInterface = true))
        )
        return ownerClass.functions.map { resolver.isOverride(OverrideResolver.Owner(ownerClass, owner), it) }
    }

    @Test
    fun `should not take member for shrunk override next to JVM method naming its relocated Kotlin class when nothing else tells relocation`() {
        // when
        // like an app shading only p/ext/, to p/app/shaded/p/ext/, its Java interface p/app/JListener taking no class which might be relocated
        val overrides = shrunkOverrideNextToJvmOverloads(
            owner = "p/app/Owner",
            listener = "p/app/JListener",
            event = "p/app/shaded/p/ext/Event",
            subEvent = "p/lib/sub/Event",
            classes = kotlinClasses("p/app/shaded/p/ext/Event" to "p/ext/Event", "p/lib/sub/Event" to "p/lib/sub/Event")
        )

        // then
        // the JVM method naming p/app/shaded/p/ext/Event, the Kotlin class whose own metadata tells p/ext/Event,
        // is the one of the @JvmOverloads function, which is not shrunk then, unlike the override
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell shrunk override of relocated owner next to JVM method of no member naming another Kotlin class of its simple name`() {
        // when
        // like an app relocated with its dependencies, from p/ to shaded/p/
        val overrides = shrunkOverrideNextToJvmOverloads(
            owner = "shaded/p/app/Owner",
            listener = "shaded/p/app/JListener",
            event = "shaded/p/ext/Event",
            subEvent = "shaded/p/lib/sub/Event",
            classes = kotlinClasses("shaded/p/ext/Event" to "p/ext/Event", "shaded/p/lib/sub/Event" to "p/lib/sub/Event")
        )

        // then
        // the JVM-only method names shaded/p/lib/sub/Event, the Kotlin class whose own metadata tells p/lib/sub/Event,
        // so it is not the relocated JVM method of the override, taking p/lib/Event, which is shrunk then, as without relocation
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell shrunk override of relocated Java supertype next to JVM method of no member when no Java member of its name takes its classes`() {
        // when
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/
        val overrides = shrunkOverrideNextToJvmOverloads(
            owner = "p/app/Owner",
            listener = "p/app/shaded/p/lib/JListener",
            event = "p/ext/Event",
            subEvent = "p/app/shaded/p/lib/sub/Event",
            classes = kotlinClasses("p/ext/Event" to "p/ext/Event", "p/app/shaded/p/lib/sub/Event" to "p/lib/sub/Event")
        )

        // then
        // the JVM methods are compared with the JVM signatures of the metadata, telling the relocation, but the JVM method of no member
        // is told only when it would be without relocation, so that the member is a shrunk override, as it is there
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not take member for shrunk override next to JVM method naming class of subpackage of relocated package which is not found`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, but p/lib/Event to p/app/shaded/p/lib/ev/Event,
        // the classes its members take missing from the classpath
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JTrap").apply {
            functions += functionTaking("tr", "p/lib/Event")
            functions += functionTaking("tr", "p/ext/Event")
            functions += functionTaking("tr", "q/two/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", listOf("tr(L$shaded/ev/Event;)V", "tr(Lp/ext/Event;)V", "tr(Lq/two/Event;)V"), interfaces = listOf("$shaded/JTrap")
                )
            ),
            unloadableClassFiles = mapOf("$shaded/JTrap" to classFile("$shaded/JTrap", listOf("tr(L$shaded/sub/Event;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // no class is found by p/app/shaded/p/lib/Event, the name the package of the Java interface would give p/lib/Event,
        // so the JVM method naming p/app/shaded/p/lib/ev/Event is the one of the member, which is not shrunk then
        assert(overrides == listOf(false, false, false))
    }

    @Test
    fun `should not take member for shrunk override next to synthetic static method of default argument naming class relocated into subpackage`() {
        // given
        // like the app relocating p/lib/Event alone into a subpackage of the relocated p/lib/, the classes its members take missing,
        // another member taking the class with a default argument, compiled to the synthetic static other$default
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JTrap").apply {
            functions += functionTaking("tr", "p/lib/Event")
            functions += functionTaking("tr", "p/ext/Event")
            functions += functionTaking("other", "p/lib/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", listOf("tr(L$shaded/ev/Event;)V", "tr(Lp/ext/Event;)V", "other(L$shaded/ev/Event;)V"),
                    interfaces = listOf("$shaded/JTrap"),
                    staticMethods = listOf("other\$default(Lp/app/Owner;L$shaded/ev/Event;ILjava/lang/Object;)V"),
                    staticAccess = Opcodes.ACC_PUBLIC or Opcodes.ACC_SYNTHETIC
                )
            ),
            unloadableClassFiles = mapOf("$shaded/JTrap" to classFile("$shaded/JTrap", listOf("tr(L$shaded/sub/Event;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the synthetic static method is the one of no @JvmStatic function, so it does not keep p/lib/Event from being told relocated alone
        assert(overrides == listOf(false, false, false))
    }

    @Test
    fun `should not take member for shrunk override next to private static method of lambda naming class relocated into subpackage`() {
        // given
        // like the app relocating p/lib/Event alone into a subpackage of the relocated p/lib/, the classes its members take missing,
        // the member taking the class declaring a lambda which takes it too, compiled to the private static tr$lambda$0
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JTrap").apply {
            functions += functionTaking("tr", "p/lib/Event")
            functions += functionTaking("tr", "p/ext/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", listOf("tr(L$shaded/ev/Event;)V", "tr(Lp/ext/Event;)V"),
                    interfaces = listOf("$shaded/JTrap"),
                    staticMethods = listOf("tr\$lambda\$0(L$shaded/ev/Event;)L$shaded/ev/Event;"),
                    staticAccess = Opcodes.ACC_PRIVATE or Opcodes.ACC_FINAL
                )
            ),
            unloadableClassFiles = mapOf("$shaded/JTrap" to classFile("$shaded/JTrap", listOf("tr(L$shaded/sub/Event;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // a private static method is the one of no function callable from outside, like of no @JvmStatic one,
        // and of no member, so it neither keeps p/lib/Event from being told relocated alone, nor is it left unexplained
        assert(overrides == listOf(false, false))
    }

    @Test
    fun `should tell override of relocated Java supertype taking class relocated into subpackage of its package which is not found`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, but p/lib/Event to p/app/shaded/p/lib/ev/Event,
        // the classes its members take missing from the classpath
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/lib/Event", "p/ext/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", listOf("on(Lp/ext/Event;L$shaded/ev/Event;)V", "on(L$shaded/ev/Event;Lp/ext/Event;)V"),
                    interfaces = listOf("$shaded/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "$shaded/JListener" to classFile("$shaded/JListener", listOf("on(Lp/ext/Event;L$shaded/ev/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Event is told relocated alone, to p/app/shaded/p/lib/ev/Event, so that the override is matched,
        // and the overload is not taken for a shrunk override
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not tell class relocated alone by static JVM method naming class of subpackage of relocated package`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, the classes its members take missing
        // from the classpath, the JVM method of its override je(p/lib/Event) removed together with the method of the Java interface,
        // like by R8, next to the static JVM method of the @JvmStatic function je(p/lib/sub/Event) of its companion object
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("je", "p/lib/Event")
        }
        // no supertype is missing, which would call for comparing the JVM methods also without relocation
        val resolver = overrideResolver(
            builtinClasses = mapOf("kotlin/Any" to kmClass("kotlin/Any")),
            loadClass = { name -> Any::class.java.takeIf { name == "java/lang/Object" } },
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", emptyList(), interfaces = listOf("$shaded/JListener"), staticMethods = listOf("je(L$shaded/sub/Event;)V")
                )
            ),
            unloadableClassFiles = mapOf(
                "$shaded/JListener" to classFile("$shaded/JListener", listOf("je(Ljava/lang/String;)V"), isInterface = true)
            )
        )

        // when
        val isOverride = resolver.isOverride(OverrideResolver.Owner(owner), owner.functions.single())

        // then
        // p/app/shaded/p/lib/sub/Event, named by a static method, which might be the JVM method of no member, is not taken
        // for p/lib/Event, relocated alone, so that the member is still a shrunk override, as before
        assert(isOverride)
    }

    @Test
    fun `should not tell class relocated alone by private static JVM method of plain name naming class of subpackage of relocated package`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, the classes its members take missing,
        // the JVM method of its override je(p/lib/Event) removed together with the method of the Java interface,
        // next to the private static JVM method of the private @JvmStatic function je(p/lib/sub/Event) of its companion object
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("je", "p/lib/Event")
        }
        // no supertype is missing, which would call for comparing the JVM methods also without relocation
        val resolver = overrideResolver(
            builtinClasses = mapOf("kotlin/Any" to kmClass("kotlin/Any")),
            loadClass = { name -> Any::class.java.takeIf { name == "java/lang/Object" } },
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", emptyList(), interfaces = listOf("$shaded/JListener"),
                    staticMethods = listOf("je(L$shaded/sub/Event;)V"), staticAccess = Opcodes.ACC_PRIVATE or Opcodes.ACC_FINAL
                )
            ),
            unloadableClassFiles = mapOf(
                "$shaded/JListener" to classFile("$shaded/JListener", listOf("je(Ljava/lang/String;)V"), isInterface = true)
            )
        )

        // when
        val isOverride = resolver.isOverride(OverrideResolver.Owner(owner), owner.functions.single())

        // then
        // a private static method of a name without a $, unlike the body of a lambda, might be the one of a @JvmStatic function,
        // so that p/app/shaded/p/lib/sub/Event is not taken for p/lib/Event, relocated alone, as before
        assert(isOverride)
    }

    @Test
    fun `should not tell class relocated alone when JVM method naming it is still the one of no signature`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, p/ext/ to s/ext/, but p/lib/Event to s/lib/ev/Event,
        // the classes its members take missing from the classpath, so that nothing tells p/ext/ relocated
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("je", "p/lib/Event")
        }
        val methods = listOf("on(Ls/ext/Event;Ls/lib/ev/Event;)V", "je(Ls/lib/ev/Event;)V")
        val resolver = overrideResolver(
            classFiles = mapOf("p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/JListener"))),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Event is not told relocated alone, and both members are told as before —
        // a guard passing before #355 too, see the next test for the JVM method of no signature naming such a class
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should fall back to no class relocated alone when JVM method of no member names class relocated alone`() {
        // given
        // like the app relocating p/lib/ to p/app/shaded/p/lib/, the classes its members take missing, while the class file
        // declares an instance method of no member naming p/app/shaded/p/lib/ev/Event, like one a bytecode tool adds
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JTrap").apply {
            functions += functionTaking("tr", "p/lib/Event")
            functions += functionTaking("tr", "p/ext/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", listOf("tr(L$shaded/ev/Event;)V", "tr(Lp/ext/Event;)V", "added(L$shaded/ev/Event;)V"),
                    interfaces = listOf("$shaded/JTrap")
                )
            ),
            unloadableClassFiles = mapOf("$shaded/JTrap" to classFile("$shaded/JTrap", listOf("tr(L$shaded/sub/Event;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // with p/lib/Event told relocated alone, added(Lp/app/shaded/p/lib/ev/Event;)V would still be the JVM method of no signature,
        // so p/lib/Event is not told, and tr(p/lib/Event) is taken for a shrunk override, as before —
        // the fallback of OverrideResolver.relocation where no relocation explains every JVM method, not a rule
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not tell class relocated alone into subpackage when the class is found by the name its package gives it`() {
        // given
        // like the app relocating p/lib/ to p/app/shaded/p/lib/, p/lib/Event found as p/app/shaded/p/lib/Event,
        // while the JVM method of tr(p/lib/Event) names p/app/shaded/p/lib/ev/Event, a class of no metadata name the class tells
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JTrap").apply {
            functions += functionTaking("tr", "p/lib/Event")
            functions += functionTaking("tr", "p/ext/Event")
        }
        val resolver = overrideResolver(
            classes = kotlinClasses("$shaded/Event" to "p/lib/Event"),
            classFiles = mapOf(
                "p/app/Owner" to classFile("p/app/Owner", listOf("tr(L$shaded/ev/Event;)V", "tr(Lp/ext/Event;)V"), interfaces = listOf("$shaded/JTrap"))
            ),
            unloadableClassFiles = mapOf("$shaded/JTrap" to classFile("$shaded/JTrap", listOf("tr(L$shaded/sub/Event;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Event is where its package would be, so the JVM method naming p/app/shaded/p/lib/ev/Event is not the one of tr(p/lib/Event),
        // which stays a shrunk override, as before #355
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell class relocated alone next to JVM method of JvmOverloads function naming it`() {
        // given
        // like the app relocating p/lib/ to p/app/shaded/p/lib/, but p/lib/Event to p/app/shaded/p/lib/ev/Event,
        // the classes its members take missing, next to @JvmOverloads fun other(e: p.lib.Event, n: Int = 0),
        // whose overload other(Lp/app/shaded/p/lib/ev/Event;)V the metadata does not tell
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JTrap").apply {
            functions += functionTaking("tr", "p/lib/Event")
            functions += functionTaking("tr", "p/ext/Event")
            functions += functionTaking("other", "p/lib/Event", "kotlin/Int").apply {
                valueParameters[1].declaresDefaultValue = true
                signature = JvmMethodSignature("other", "(Lp/lib/Event;I)V")
            }
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("tr(L$shaded/ev/Event;)V", "tr(Lp/ext/Event;)V", "other(L$shaded/ev/Event;I)V", "other(L$shaded/ev/Event;)V"),
                    interfaces = listOf("$shaded/JTrap")
                )
            ),
            unloadableClassFiles = mapOf("$shaded/JTrap" to classFile("$shaded/JTrap", listOf("tr(L$shaded/sub/Event;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the overload is the JVM method of the function, dropping the parameter declaring a default value, not of no member,
        // so p/lib/Event is told relocated alone, and tr(p/lib/Event) is not taken for a shrunk override
        assert(overrides == listOf(false, false, false))
    }

    @Test
    fun `should tell override of relocated Java supertype next to class left in subpackage of its original package`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // a subpackage of the package it leaves, the Java interface taking a Java class of p/lib/, which tells no name of its own
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
        }
        val methods = listOf("sh(Lp/ext/JEvent;Ls/lib/JEv;)V", "on(Lp/ext/Event;Lp/lib/zz/Event;)V")
        val resolver = overrideResolver(
            classFiles = mapOf("p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/JListener"))),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Event is told relocated alone, so that p/lib/, relocated to s/lib/ like the Java interface, is told,
        // and the JVM method of the Java interface taking p/lib/JEv, named s/lib/JEv, is the one of the override
        assert(overrides == listOf(true, true))
    }

    /**
     * The owner of `should tell override of relocated Java supertype next to class left in subpackage of its original package`,
     * overriding `sh(p/ext/JEvent, p/lib/JEv)` and `on(p/ext/Event, p/lib/Event)` of the Java interface `p/lib/JListener`.
     */
    private fun leftInSubpackageOwner() = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
        functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
        functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
    }

    /**
     * The resolver of `should tell override of relocated Java supertype next to class left in subpackage of its original package`,
     * like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
     * the class file of `p/app/Owner` declaring the [extraMethods] and the [staticMethods] too.
     */
    private fun leftInSubpackageResolver(
        extraMethods: List<String> = emptyList(),
        staticMethods: List<String> = emptyList(),
        classes: Map<String, KmClass> = emptyMap(),
        classFiles: Map<String, ByteArray> = emptyMap()
    ): OverrideResolver {
        val methods = listOf("sh(Lp/ext/JEvent;Ls/lib/JEv;)V", "on(Lp/ext/Event;Lp/lib/zz/Event;)V")
        return overrideResolver(
            classes = classes,
            classFiles = classFiles + (
                "p/app/Owner" to classFile(
                    "p/app/Owner", methods + extraMethods, interfaces = listOf("s/lib/JListener"), staticMethods = staticMethods
                )
            ),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )
    }

    /**
     * The companion object of `p/app/Owner` declaring `@JvmStatic @JvmOverloads fun jo(e: [parameterClass], n: Int = 0)`,
     * by its metadata, and by its class file, declaring the [jvmMethods].
     */
    private fun jvmStaticCompanion(parameterClass: String, jvmMethods: List<String>): Pair<Map<String, KmClass>, Map<String, ByteArray>> {
        val companion = kmClass("p/app/Owner.Companion").apply {
            functions += functionTaking("jo", parameterClass, "kotlin/Int").apply {
                valueParameters[1].declaresDefaultValue = true
                signature = JvmMethodSignature("jo", "(L$parameterClass;I)V")
            }
        }
        return mapOf("p/app/Owner.Companion" to companion) to
            mapOf("p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", jvmMethods))
    }

    @Test
    fun `should tell class left in subpackage of its package next to static JVM methods of JvmStatic function of companion object`() {
        // given
        // the static JVM methods of @JvmStatic @JvmOverloads fun jo(e: p.lib.Event, n: Int = 0) of the companion object,
        // delegating to its own JVM methods of the same descriptors
        val owner = leftInSubpackageOwner().apply { companionObject = "Companion" }
        val jvmMethods = listOf("jo(Lp/lib/zz/Event;I)V", "jo(Lp/lib/zz/Event;)V")
        val (classes, classFiles) = jvmStaticCompanion("p/lib/Event", jvmMethods)
        val resolver = leftInSubpackageResolver(staticMethods = jvmMethods, classes = classes, classFiles = classFiles)

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the static methods are the JVM methods of the members of the companion object, naming p/lib/Event as its signature does,
        // so they do not keep p/lib/Event from being told relocated alone
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should not tell class left in subpackage of its package next to static JVM method which companion object does not declare`() {
        // given
        // a static JVM method naming p/lib/zz/Event, like one a bytecode tool adds, which the companion object does not declare
        val owner = leftInSubpackageOwner().apply { companionObject = "Companion" }
        val (classes, classFiles) = jvmStaticCompanion("p/lib/Event", listOf("jo(Lp/lib/zz/Event;I)V", "jo(Lp/lib/zz/Event;)V"))
        val resolver = leftInSubpackageResolver(staticMethods = listOf("added(Lp/lib/zz/Event;)V"), classes = classes, classFiles = classFiles)

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the static method might be the JVM method of no member naming another class, so p/lib/Event is not told, as before
        assert(overrides == listOf(false, false))
    }

    @Test
    fun `should not tell class left in subpackage of its package next to static JVM method of companion object taking another class`() {
        // given
        // the static JVM methods of @JvmStatic @JvmOverloads fun jo(e: p.lib.sub.Event, n: Int = 0) of the companion object,
        // naming p/lib/zz/Event, which p/lib/sub/Event is relocated to then
        val owner = leftInSubpackageOwner().apply { companionObject = "Companion" }
        val jvmMethods = listOf("jo(Lp/lib/zz/Event;I)V", "jo(Lp/lib/zz/Event;)V")
        val (classes, classFiles) = jvmStaticCompanion("p/lib/sub/Event", jvmMethods)
        val resolver = leftInSubpackageResolver(staticMethods = jvmMethods, classes = classes, classFiles = classFiles)

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Event told relocated to p/lib/zz/Event would not explain the JVM methods of the companion object, so it is not told
        assert(overrides == listOf(false, false))
    }

    @Test
    fun `should tell classes left in subpackage of its package which static JVM method of companion object names next to class not told`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // p/lib/JEv to p/lib/yy/JEv, and p/lib/Other to q/Other, the classes missing, next to the static JVM method
        // of @JvmStatic fun jo(e: p.lib.JEv, o: p.lib.Other) of the companion object, which nothing tells q/Other of
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            companionObject = "Companion"
        }
        val companion = kmClass("p/app/Owner.Companion").apply { functions += functionTaking("jo", "p/lib/JEv", "p/lib/Other") }
        val methods = listOf("on(Lp/ext/Event;Lp/lib/zz/Event;)V", "sh(Lp/ext/JEvent;Lp/lib/yy/JEv;)V")
        val delegate = "jo(Lp/lib/yy/JEv;Lq/Other;)V"
        val resolver = overrideResolver(
            classes = mapOf("p/app/Owner.Companion" to companion),
            classFiles = mapOf(
                "p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/JListener"), staticMethods = listOf(delegate)),
                "p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", listOf(delegate))
            ),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Event is told relocated alone, so that the override taking it is matched, as before,
        // and so is p/lib/JEv, as the static method names p/lib/yy/JEv where the signature of the companion object takes p/lib/JEv,
        // though nothing tells q/Other, so that the override taking p/lib/JEv is matched too
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should tell class left in subpackage of merged package next to static JVM method of companion object naming another one`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ and p/ext/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // and p/lib/JEv to p/lib/yy/JEv, p/lib/Event missing, next to the static JVM method
        // of @JvmStatic fun jo(e: p.lib.JEv) of the companion object
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            companionObject = "Companion"
        }
        val companion = kmClass("p/app/Owner.Companion").apply { functions += functionTaking("jo", "p/lib/JEv") }
        val methods = listOf("on(Ls/lib/Event;Lp/lib/zz/Event;)V", "sh(Ls/lib/JEvent;Lp/lib/yy/JEv;)V")
        val delegate = "jo(Lp/lib/yy/JEv;)V"
        val resolver = overrideResolver(
            classes = mapOf("p/app/Owner.Companion" to companion) + kotlinClasses(
                "s/lib/Event" to "p/ext/Event", "s/lib/JEvent" to "p/ext/JEvent", "p/lib/yy/JEv" to "p/lib/JEv",
                "s/lib/Other" to "p/lib/Other", "s/lib/sub/Event" to "p/lib/sub/Event"
            ),
            classFiles = mapOf(
                "p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/JListener"), staticMethods = listOf(delegate)),
                "p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", listOf(delegate))
            ),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/JEv, which the static method names, is left out as before, as telling it relocated alone too
        // would not tell the merged package, so that p/lib/Event is told alone, and the override taking it is matched
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should tell missing class left in subpackage of merged package which static JVM method of companion object names`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ and p/ext/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // and p/lib/JEv to p/lib/yy/JEv, p/lib/Event missing, next to the static JVM method
        // of @JvmStatic fun js(e: p.lib.Event) of the companion object
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            companionObject = "Companion"
        }
        val companion = kmClass("p/app/Owner.Companion").apply { functions += functionTaking("js", "p/lib/Event") }
        val methods = listOf("on(Ls/lib/Event;Lp/lib/zz/Event;)V", "sh(Ls/lib/JEvent;Lp/lib/yy/JEv;)V")
        val delegate = "js(Lp/lib/zz/Event;)V"
        val resolver = overrideResolver(
            classes = mapOf("p/app/Owner.Companion" to companion) + kotlinClasses(
                "s/lib/Event" to "p/ext/Event", "s/lib/JEvent" to "p/ext/JEvent", "p/lib/yy/JEv" to "p/lib/JEv",
                "s/lib/Other" to "p/lib/Other", "s/lib/sub/Event" to "p/lib/sub/Event"
            ),
            classFiles = mapOf(
                "p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/JListener"), staticMethods = listOf(delegate)),
                "p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", listOf(delegate))
            ),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the static method is the one of the signature of the companion object when p/lib/Event is told relocated alone,
        // so it tells p/lib/Event with p/lib/JEv, and the override taking it is matched
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should not tell class which static JVM method of companion object names relocated alone when package merged onto unmoved one`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/ext/, the name of the package not relocated,
        // but p/lib/Event to p/lib/zz/Event, and p/lib/JEv to p/lib/yy/JEv, p/lib/Event missing, next to the static JVM method
        // of @JvmStatic fun d1(e: p.lib.JEv) of the companion object
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            companionObject = "Companion"
        }
        val companion = kmClass("p/app/Owner.Companion").apply { functions += functionTaking("d1", "p/lib/JEv") }
        val methods = listOf("on(Lp/ext/Event;Lp/lib/zz/Event;)V", "sh(Lp/ext/JEvent;Lp/lib/yy/JEv;)V")
        val delegate = "d1(Lp/lib/yy/JEv;)V"
        val resolver = overrideResolver(
            classes = mapOf("p/app/Owner.Companion" to companion) + kotlinClasses(
                "p/ext/Event" to "p/ext/Event", "p/ext/JEvent" to "p/ext/JEvent", "p/lib/yy/JEv" to "p/lib/JEv",
                "p/ext/Other" to "p/lib/Other", "p/ext/sub/Event" to "p/lib/sub/Event"
            ),
            classFiles = mapOf(
                "p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("p/ext/JListener"), staticMethods = listOf(delegate)),
                "p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", listOf(delegate))
            ),
            unloadableClassFiles = mapOf("p/ext/JListener" to classFile("p/ext/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/JEv told relocated alone too would leave p/lib/ told relocated to p/ext/ by the supertype alone,
        // translating p/ext/Event back to p/lib/Event, so that on(…) would be explained by no signature:
        // only p/lib/Event is told relocated alone, as before, which explains every JVM method
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should tell override of Java supertype of merged package next to classes left in subpackages of its package`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ and p/ext/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // and p/lib/JEv to p/lib/yy/JEv, p/lib/Event missing, with no companion object
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
        }
        val methods = listOf("on(Ls/lib/Event;Lp/lib/zz/Event;)V", "sh(Ls/lib/JEvent;Lp/lib/yy/JEv;)V")
        val resolver = overrideResolver(
            classes = kotlinClasses(
                "s/lib/Event" to "p/ext/Event", "s/lib/JEvent" to "p/ext/JEvent", "p/lib/yy/JEv" to "p/lib/JEv",
                "s/lib/Other" to "p/lib/Other", "s/lib/sub/Event" to "p/lib/sub/Event"
            ),
            classFiles = mapOf("p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/JListener"))),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/, told relocated to s/lib/ only by p/lib/JListener, is told by the class, so that s/lib/,
        // which p/ext/ is relocated to as well, translates s/lib/Event back to p/ext/Event, and p/lib/Event is told relocated alone
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should tell override of Java supertype of merged packages next to function taking class of both packages`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ and p/ext/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // and p/lib/JEv to p/lib/yy/JEv, p/lib/Event missing, next to fun mo(o: p.lib.Other), named mo(Ls/lib/Other;)V,
        // and the static JVM method of @JvmStatic fun a(e: p.lib.Event) of the companion object
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("mo", "p/lib/Other")
            companionObject = "Companion"
        }
        val companion = kmClass("p/app/Owner.Companion").apply { functions += functionTaking("a", "p/lib/Event") }
        val methods = listOf("on(Ls/lib/Event;Lp/lib/zz/Event;)V", "sh(Ls/lib/JEvent;Lp/lib/yy/JEv;)V")
        val delegate = "a(Lp/lib/zz/Event;)V"
        val resolver = overrideResolver(
            classes = mapOf("p/app/Owner.Companion" to companion) + kotlinClasses(
                "s/lib/Event" to "p/ext/Event", "s/lib/JEvent" to "p/ext/JEvent", "p/lib/yy/JEv" to "p/lib/JEv",
                "s/lib/Other" to "p/lib/Other", "s/lib/sub/Event" to "p/lib/sub/Event"
            ),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", methods + "mo(Ls/lib/Other;)V", interfaces = listOf("s/lib/JListener"), staticMethods = listOf(delegate)
                ),
                "p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", listOf(delegate))
            ),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // s/lib/, which the JVM methods tell both p/lib/ and p/ext/ relocated to, translates neither back as a package,
        // but the classes paired in it are told one by one, s/lib/Other of p/lib/Other, s/lib/Event of p/ext/Event,
        // so that p/lib/Event is told relocated alone, and the override taking it is matched
        assert(overrides == listOf(true, true, false))
    }

    @Test
    fun `should tell missing class left in subpackage of merged package which static JVM method names next to class not told`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ and p/ext/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // and p/lib/JEv to p/lib/yy/JEv, p/lib/Event missing, next to the static JVM method
        // of @JvmStatic fun a(s: p.lib.sub.Event, e: p.lib.Event) of the companion object, named a(Ls/lib/sub/Event;Lp/lib/zz/Event;)V
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            companionObject = "Companion"
        }
        val companion = kmClass("p/app/Owner.Companion").apply { functions += functionTaking("a", "p/lib/sub/Event", "p/lib/Event") }
        val methods = listOf("on(Ls/lib/Event;Lp/lib/zz/Event;)V", "sh(Ls/lib/JEvent;Lp/lib/yy/JEv;)V")
        val delegate = "a(Ls/lib/sub/Event;Lp/lib/zz/Event;)V"
        val resolver = overrideResolver(
            classes = mapOf("p/app/Owner.Companion" to companion) + kotlinClasses(
                "s/lib/Event" to "p/ext/Event", "s/lib/JEvent" to "p/ext/JEvent", "p/lib/yy/JEv" to "p/lib/JEv",
                "s/lib/Other" to "p/lib/Other", "s/lib/sub/Event" to "p/lib/sub/Event"
            ),
            classFiles = mapOf(
                "p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/JListener"), staticMethods = listOf(delegate)),
                "p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", listOf(delegate))
            ),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the static method names p/lib/zz/Event where the signature of the companion object takes p/lib/Event,
        // so it explains p/lib/Event told relocated alone, though s/lib/sub/Event, of p/lib/sub/, is not told,
        // and the override taking p/lib/Event is matched
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should tell overrides of Java supertypes of two merged packages next to static JVM methods of companion object`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ and p/aux/ to m/, but p/lib/Event to p/lib/zz/Event,
        // and p/lib/JEv to p/lib/yy/JEv, p/lib/JEv missing, next to the static JVM methods
        // of @JvmStatic fun d1(e: p.lib.JEv, a: p.aux.AuxEvent) and fun d2(e: p.lib.Event, o: p.lib.Other) of the companion object
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            supertypes += type("p/aux/AuxListener")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("ax", "p/aux/AuxEvent", "p/lib/Event")
            companionObject = "Companion"
        }
        val companion = kmClass("p/app/Owner.Companion").apply {
            functions += functionTaking("d1", "p/lib/JEv", "p/aux/AuxEvent")
            functions += functionTaking("d2", "p/lib/Event", "p/lib/Other")
        }
        val methods = listOf("on(Lp/ext/Event;Lp/lib/zz/Event;)V", "sh(Lp/ext/JEvent;Lp/lib/yy/JEv;)V")
        val auxMethods = listOf("ax(Lm/AuxEvent;Lp/lib/zz/Event;)V")
        val delegates = listOf("d1(Lp/lib/yy/JEv;Lm/AuxEvent;)V", "d2(Lp/lib/zz/Event;Lm/Other;)V")
        val resolver = overrideResolver(
            classes = mapOf("p/app/Owner.Companion" to companion) + kotlinClasses(
                "p/ext/Event" to "p/ext/Event", "p/ext/JEvent" to "p/ext/JEvent", "p/lib/zz/Event" to "p/lib/Event",
                "m/AuxEvent" to "p/aux/AuxEvent", "m/Other" to "p/lib/Other"
            ),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", methods + auxMethods, interfaces = listOf("m/JListener", "m/AuxListener"), staticMethods = delegates
                ),
                "p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", delegates)
            ),
            unloadableClassFiles = mapOf(
                "m/JListener" to classFile("m/JListener", methods, isInterface = true),
                "m/AuxListener" to classFile("m/AuxListener", auxMethods, isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/, told relocated to m/ only by p/lib/JListener, is told by the class, so that m/, which p/aux/ is relocated to as well,
        // translates m/AuxEvent back, and p/lib/JEv is told relocated alone, so that the override taking it is matched
        assert(overrides == listOf(true, true, true))
    }

    @Test
    fun `should tell override of Java supertype of merged packages next to overloads of the same shape taking classes of both`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ and p/ext/ to m/, but p/lib/Event to p/lib/zz/Event,
        // p/lib/Event missing, next to fun g(e: p.lib.Event) and fun g(e: p.ext.Event), named g(Lp/lib/zz/Event;)V and g(Lm/Event;)V
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("g", "p/lib/Event")
            functions += functionTaking("g", "p/ext/Event")
        }
        val methods = listOf("on(Lm/Event;Lp/lib/zz/Event;)V", "sh(Lm/JEvent;Lm/JEv;)V")
        val resolver = overrideResolver(
            classes = kotlinClasses("m/Event" to "p/ext/Event", "m/JEvent" to "p/ext/JEvent", "m/JEv" to "p/lib/JEv"),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", methods + "g(Lp/lib/zz/Event;)V" + "g(Lm/Event;)V", interfaces = listOf("m/JListener")
                )
            ),
            unloadableClassFiles = mapOf("m/JListener" to classFile("m/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/ext/ stays told relocated to m/ as a whole, though the JVM methods of the overloads of one shape might pair
        // p/lib/Event with m/Event, so that m/Event is still found as p/ext/Event, and the override is matched, as before
        assert(overrides == listOf(true, true, false, false))
    }

    @Test
    fun `should not take overload for override in swapped packages next to class of another package merged there`() {
        // given
        // like an app shading its dependencies, relocating p/lib/sub/ to p/lib/, p/lib/ to p/lib/old/, and p/ext/JEvent to p/lib/old/JEvent,
        // the overload on(p/ext/Event, p/lib/sub/Event) of the override on(p/ext/Event, p/lib/Event) named on(Lp/ext/Event;Lp/lib/Event;)V,
        // next to p/ext/Event, left where it is, and the static JVM method of @JvmStatic fun d1(e: p.ext.JEvent, a: p.aux.AuxEvent)
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            supertypes += type("p/aux/AuxListener")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("ax", "p/aux/AuxEvent", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event")
            companionObject = "Companion"
        }
        val companion = kmClass("p/app/Owner.Companion").apply { functions += functionTaking("d1", "p/ext/JEvent", "p/aux/AuxEvent") }
        val methods = listOf("on(Lp/ext/Event;Lp/lib/old/Event;)V", "sh(Lp/lib/old/JEvent;Lp/lib/old/JEv;)V")
        val auxMethods = listOf("ax(Lp/aux/AuxEvent;Lp/lib/old/Event;)V")
        val delegate = "d1(Lp/lib/old/JEvent;Lp/aux/AuxEvent;)V"
        val resolver = overrideResolver(
            classes = mapOf("p/app/Owner.Companion" to companion) + kotlinClasses(
                "p/lib/old/Event" to "p/lib/Event", "p/lib/Event" to "p/lib/sub/Event", "p/lib/old/JEv" to "p/lib/JEv",
                "p/lib/old/JEvent" to "p/ext/JEvent", "p/ext/Event" to "p/ext/Event", "p/aux/AuxEvent" to "p/aux/AuxEvent"
            ),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", methods + auxMethods + "on(Lp/ext/Event;Lp/lib/Event;)V",
                    interfaces = listOf("p/lib/old/JListener", "p/aux/AuxListener"), staticMethods = listOf(delegate)
                ),
                "p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", listOf(delegate))
            ),
            unloadableClassFiles = mapOf(
                "p/lib/old/JListener" to classFile("p/lib/old/JListener", methods, isInterface = true),
                "p/aux/AuxListener" to classFile("p/aux/AuxListener", auxMethods, isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/ext/ and p/lib/ both told relocated to p/lib/old/ keep it from being translated back, so that the JVM method
        // of the overload, naming p/lib/Event by the metadata name of p/lib/Event, is not taken for the one of an override, as before, see #355
        assert(overrides == listOf(true, true, true, false))
    }

    @Test
    fun `should not take overload for override next to static JVM method of companion object of its shape in swapped packages`() {
        // given
        // like an app shading its dependencies, relocating p/lib/sub/ to p/lib/, and p/lib/ to p/lib/old/,
        // the overload on(p/ext/Event, p/lib/sub/Event) of the override on(p/ext/Event, p/lib/Event) named on(Lp/ext/Event;Lp/lib/Event;)V,
        // next to the static JVM method of @JvmStatic fun on(e: p.lib.sub.Event, f: p.ext.Event) of the companion object
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event")
            companionObject = "Companion"
        }
        val companion = kmClass("p/app/Owner.Companion").apply { functions += functionTaking("on", "p/lib/sub/Event", "p/ext/Event") }
        val methods = listOf("on(Lp/ext/Event;Lp/lib/old/Event;)V", "sh(Lp/ext/JEvent;Lp/lib/old/JEv;)V")
        val delegate = "on(Lp/lib/Event;Lp/ext/Event;)V"
        val resolver = overrideResolver(
            classes = mapOf("p/app/Owner.Companion" to companion) + kotlinClasses(
                "p/lib/old/Event" to "p/lib/Event", "p/lib/Event" to "p/lib/sub/Event", "p/lib/old/JEv" to "p/lib/JEv", "p/ext/Event" to "p/ext/Event"
            ),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", methods + "on(Lp/ext/Event;Lp/lib/Event;)V", interfaces = listOf("p/lib/old/JListener"),
                    staticMethods = listOf(delegate)
                ),
                "p/app/Owner.Companion" to classFile("p/app/Owner\$Companion", listOf(delegate))
            ),
            unloadableClassFiles = mapOf("p/lib/old/JListener" to classFile("p/lib/old/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the swapped packages name the classes of each other, so that the JVM methods cannot tell the overload from an override,
        // while the static method of its shape, of a member of the companion object, keeps it from being taken for one,
        // as a false override is worse than one which is not told, as before, see isShrunk
        assert(overrides == listOf(true, true, false))
    }

    @Test
    fun `should tell class left in subpackage of its package next to JVM methods of JvmOverloads function of mangled name`() {
        // given
        // @JvmOverloads fun ov(e: p.lib.Event, n: UInt = 0u), and fun ov2(e: p.lib.Event, n: UInt = 0u, m: Int = 1),
        // whose JVM names are mangled for the UInt parameter, their overloads named by the hash of the parameters left,
        // or not mangled, when no UInt is left, as kotlinc 2.4.21 compiles them
        val owner = leftInSubpackageOwner().apply {
            functions += functionTaking("ov", "p/lib/Event", "kotlin/UInt").apply {
                valueParameters[1].declaresDefaultValue = true
                signature = JvmMethodSignature("ov-Qn1smSk", "(Lp/lib/Event;I)V")
            }
            functions += functionTaking("ov2", "p/lib/Event", "kotlin/UInt", "kotlin/Int").apply {
                valueParameters[1].declaresDefaultValue = true
                valueParameters[2].declaresDefaultValue = true
                signature = JvmMethodSignature("ov2-OsBMiQA", "(Lp/lib/Event;II)V")
            }
        }
        val resolver = leftInSubpackageResolver(
            extraMethods = listOf(
                "ov-Qn1smSk(Lp/lib/zz/Event;I)V", "ov(Lp/lib/zz/Event;)V",
                "ov2-OsBMiQA(Lp/lib/zz/Event;II)V", "ov2-Qn1smSk(Lp/lib/zz/Event;I)V", "ov2(Lp/lib/zz/Event;)V"
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the overloads are the JVM methods of the functions, so that p/lib/Event is told relocated alone
        assert(overrides == listOf(true, true, false, false))
    }

    @Test
    fun `should tell class left in subpackage of its package next to JVM methods of internal JvmOverloads function of mangled name`() {
        // given
        // @JvmOverloads internal fun ov(e: p.lib.Event, n: UInt = 0u), and internal fun ov2(e: p.lib.Event, n: UInt = 0u, m: Int = 1)
        // of the module app, whose JVM names end with the module name, also of their overloads, after the hash, if any,
        // as kotlinc 2.4.21 compiles them
        val owner = leftInSubpackageOwner().apply {
            functions += functionTaking("ov", "p/lib/Event", "kotlin/UInt").apply {
                valueParameters[1].declaresDefaultValue = true
                signature = JvmMethodSignature("ov-Qn1smSk\$app", "(Lp/lib/Event;I)V")
            }
            functions += functionTaking("ov2", "p/lib/Event", "kotlin/UInt", "kotlin/Int").apply {
                valueParameters[1].declaresDefaultValue = true
                valueParameters[2].declaresDefaultValue = true
                signature = JvmMethodSignature("ov2-OsBMiQA\$app", "(Lp/lib/Event;II)V")
            }
        }
        val resolver = leftInSubpackageResolver(
            extraMethods = listOf(
                "ov-Qn1smSk\$app(Lp/lib/zz/Event;I)V", "ov\$app(Lp/lib/zz/Event;)V",
                "ov2-OsBMiQA\$app(Lp/lib/zz/Event;II)V", "ov2-Qn1smSk\$app(Lp/lib/zz/Event;I)V", "ov2\$app(Lp/lib/zz/Event;)V"
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the overloads are the JVM methods of the functions, so that p/lib/Event is told relocated alone
        assert(overrides == listOf(true, true, false, false))
    }

    @Test
    fun `should not tell overloads of internal JvmOverloads function of mangled name by another module name`() {
        // given
        // the overload of @JvmOverloads internal fun ov(e: p.lib.Event, n: UInt = 0u) of the module app,
        // next to a JVM method of the same descriptor of another module name, like one a bytecode tool adds
        val owner = leftInSubpackageOwner().apply {
            functions += functionTaking("ov", "p/lib/Event", "kotlin/UInt").apply {
                valueParameters[1].declaresDefaultValue = true
                signature = JvmMethodSignature("ov-Qn1smSk\$app", "(Lp/lib/Event;I)V")
            }
        }
        val resolver = leftInSubpackageResolver(
            extraMethods = listOf("ov-Qn1smSk\$app(Lp/lib/zz/Event;I)V", "ov\$other(Lp/lib/zz/Event;)V")
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // ov${'$'}other is the JVM method of no member, so that p/lib/Event is not told relocated alone
        assert(overrides == listOf(false, false, false))
    }

    @Test
    fun `should tell class left in subpackage of its package next to JVM method of JvmOverloads suspend function`() {
        // given
        // @JvmOverloads suspend fun su(e: p.lib.Event, n: Int = 0), whose overload keeps the trailing Continuation
        val continuation = "Lkotlin/coroutines/Continuation;"
        val owner = leftInSubpackageOwner().apply {
            functions += functionTaking("su", "p/lib/Event", "kotlin/Int").apply {
                isSuspend = true
                valueParameters[1].declaresDefaultValue = true
                signature = JvmMethodSignature("su", "(Lp/lib/Event;I$continuation)Ljava/lang/Object;")
            }
        }
        val resolver = leftInSubpackageResolver(
            extraMethods = listOf("su(Lp/lib/zz/Event;I$continuation)Ljava/lang/Object;", "su(Lp/lib/zz/Event;$continuation)Ljava/lang/Object;")
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the overload is the JVM method of the suspend function, so that p/lib/Event is told relocated alone
        assert(overrides == listOf(true, true, false))
    }

    @Test
    fun `should not tell overloads of function of malformed JVM descriptor next to class left in subpackage of its package`() {
        // given
        // a function declaring a default value, whose JVM descriptor in the metadata is malformed, next to a JVM method
        // naming p/lib/zz/Event, which is then the one of no member
        val owner = leftInSubpackageOwner().apply {
            functions += functionTaking("bad", "p/lib/Event", "kotlin/Int").apply {
                valueParameters[1].declaresDefaultValue = true
                signature = JvmMethodSignature("bad", "(Lp/lib/Event;I")
            }
        }
        val resolver = leftInSubpackageResolver(extraMethods = listOf("bad(Lp/lib/zz/Event;)V"))

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the malformed descriptor tells no overload, so that p/lib/Event is not told relocated alone, as before #380
        assert(overrides == listOf(false, false, false))
    }

    @Test
    fun `should tell override of Java supertype relocated alone into subpackage of relocated package of its parameter classes`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/JListener to s/lib/api/JListener,
        // the classes its members take missing from the classpath
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
        }
        val methods = listOf("sh(Lp/ext/JEvent;Ls/lib/JEv;)V", "on(Lp/ext/Event;Ls/lib/Event;)V")
        val resolver = overrideResolver(
            classFiles = mapOf("p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/api/JListener"))),
            unloadableClassFiles = mapOf("s/lib/api/JListener" to classFile("s/lib/api/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the Java interface is told relocated alone, by the name the class file refers to it by,
        // so that p/lib/, relocated to s/lib/ as the JVM methods of the class tell, is told, and the overrides are matched
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should not tell package past Java supertype relocated alone by nested classes of one top-level class`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/JListener to s/lib/api/JListener,
        // the members taking only the classes nested in p/lib/Outer, the classes missing from the classpath
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Outer.A").apply {
                signature = JvmMethodSignature("on", "(Lp/ext/Event;Lp/lib/Outer\$A;)V")
            }
            functions += functionTaking("on", "p/lib/Outer.B").apply { signature = JvmMethodSignature("on", "(Lp/lib/Outer\$B;)V") }
        }
        val methods = listOf("on(Lp/ext/Event;Ls/lib/Outer\$A;)V", "on(Ls/lib/Outer\$B;)V")
        val resolver = overrideResolver(
            classFiles = mapOf("p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/api/JListener"))),
            unloadableClassFiles = mapOf("s/lib/api/JListener" to classFile("s/lib/api/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the nested classes are relocated with their top-level class, which counts once, see notDirectCounts,
        // as the JVM methods might pair one class wrong, so that p/lib/ is not told past the Java interface, as before #380
        assert(overrides == listOf(false, false))
    }

    @Test
    fun `should not tell package past Java supertype relocated alone by class relocated to root package`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/JListener to s/lib/api/JListener,
        // and p/lib/Event to the root package, the classes its members take missing from the classpath
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
        }
        val methods = listOf("sh(Lp/ext/JEvent;Ls/lib/JEv;)V", "on(Lp/ext/Event;LEvent;)V")
        val resolver = overrideResolver(
            classFiles = mapOf("p/app/Owner" to classFile("p/app/Owner", methods, interfaces = listOf("s/lib/api/JListener"))),
            unloadableClassFiles = mapOf("s/lib/api/JListener" to classFile("s/lib/api/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Event, relocated class by class to the root package, tells nothing of p/lib/, see notDirectCounts,
        // so that only p/lib/JEv pairs it, too little to tell p/lib/ past the Java interface, as before #380,
        // while the override taking p/lib/Event is matched by the class told one by one
        assert(overrides == listOf(false, true))
    }

    @Test
    fun `should fall back to no class relocated alone when JVM method of no member names class left in subpackage of its package`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // while the class file declares an instance method of no member naming p/lib/zz/Event, like one a bytecode tool adds
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
        }
        val methods = listOf("sh(Lp/ext/JEvent;Ls/lib/JEv;)V", "on(Lp/ext/Event;Lp/lib/zz/Event;)V")
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile("p/app/Owner", methods + "added(Lp/lib/zz/Event;)V", interfaces = listOf("s/lib/JListener"))
            ),
            unloadableClassFiles = mapOf("s/lib/JListener" to classFile("s/lib/JListener", methods, isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Event is not told relocated alone, but paired with p/lib/zz/Event as before, relocating p/lib/ to two packages,
        // so that neither is told, as before #380 — the fallback of OverrideResolver.relocation
        // where no relocation explains every JVM method, not a rule: the overrides are missed, but the members still listed
        assert(overrides == listOf(false, false))
    }

    @Test
    fun `should not tell class left in subpackage of its package next to shrunk member taking another class of the package`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // and p/lib/Other to p/lib/yy/Other, the Kotlin classes its members take missing from the classpath,
        // the JVM method of the overload on(p/ext/Event, p/lib/Event) shrunk away, next to the static JVM method
        // of a @JvmStatic function of the companion object taking p/lib/sub/Event
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JOth").apply {
            functions += functionTaking("on", "p/lib/Other")
            functions += functionTaking("je", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", listOf("on(Lp/lib/yy/Other;)V", "je(Lp/lib/zz/Event;)V"), interfaces = listOf("s/lib/JOth"),
                    staticMethods = listOf("on(Lp/ext/Event;Ls/lib/sub/Event;)V")
                )
            ),
            unloadableClassFiles = mapOf(
                "s/lib/JOth" to classFile("s/lib/JOth", listOf("on(Lp/lib/yy/Other;)V", "je(Lp/lib/zz/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Other told relocated alone would let p/lib/, relocated to s/lib/, locate p/lib/Event, which no JVM method pairs,
        // at s/lib/Event, taking the shrunk overload for an override, so it is not told, as before
        assert(overrides == listOf(false, false, false))
    }

    /**
     * The members of `AOvS` of the #355 harness, whose overloads on(p/ext/Event, p/lib/Event) and on(p/lib/Event, p/ext/Event)
     * the JVM methods cannot pair when the class of p/lib/Event is relocated alone, and missing.
     */
    private fun overloadsOwner() = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
        functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
        functions += functionTaking("on", "p/lib/Event", "p/ext/Event")
        functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event")
        functions += functionTaking("on", "p/lib/Other")
        functions += functionTaking("on", "q/two/Event")
        functions += functionTaking("je", "p/lib/Event")
        functions += functionTaking("je", "p/ext/Event")
        functions += functionTaking("je", "p/lib/sub/Event")
        functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
        functions += functionTaking("sh", "p/ext/JEvent", "p/lib/sub/JEv")
    }

    @Test
    fun `should not tell package past Java supertype relocated alone when JVM methods leave overloads unpaired`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/Event to s/lib/ev/Event,
        // and p/lib/JListener to s/lib/api/JListener, the Kotlin classes its members take missing from the classpath,
        // the JVM method of the override je(p/lib/Event) shrunk away
        val owner = overloadsOwner()
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf(
                        "on(Lp/ext/Event;Ls/lib/ev/Event;)V", "on(Ls/lib/ev/Event;Lp/ext/Event;)V", "on(Lp/ext/Event;Ls/lib/sub/Event;)V",
                        "on(Ls/lib/Other;)V", "on(Lq/two/Event;)V", "je(Lp/ext/Event;)V", "je(Ls/lib/sub/Event;)V",
                        "sh(Lp/ext/JEvent;Ls/lib/JEv;)V", "sh(Lp/ext/JEvent;Ls/lib/sub/JEv;)V"
                    ),
                    interfaces = listOf("s/lib/api/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "s/lib/api/JListener" to classFile(
                    "s/lib/api/JListener",
                    listOf("on(Lp/ext/Event;Ls/lib/ev/Event;)V", "on(Ls/lib/Other;)V", "je(Ls/lib/ev/Event;)V", "sh(Lp/ext/JEvent;Ls/lib/JEv;)V"),
                    isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/, relocated to s/lib/ as p/lib/Other and p/lib/JEv tell, would locate p/lib/Event at s/lib/Event,
        // taking on(p/lib/Event, p/ext/Event) for a shrunk override, so it is not told, as before
        assert(overrides == List(10) { false })
    }

    @Test
    fun `should not tell class left in subpackage of its package when JVM methods leave overloads unpaired`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to s/lib/, but p/lib/Event to p/lib/zz/Event,
        // and p/lib/Other to p/lib/yy/Other, the Kotlin classes its members take missing from the classpath,
        // the JVM method of the override on(p/ext/Event, p/lib/Event) shrunk away
        val owner = overloadsOwner()
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf(
                        "on(Lp/lib/zz/Event;Lp/ext/Event;)V", "on(Lp/ext/Event;Ls/lib/sub/Event;)V", "on(Lp/lib/yy/Other;)V",
                        "on(Lq/two/Event;)V", "je(Lp/lib/zz/Event;)V", "je(Lp/ext/Event;)V", "je(Ls/lib/sub/Event;)V",
                        "sh(Lp/ext/JEvent;Ls/lib/JEv;)V", "sh(Lp/ext/JEvent;Ls/lib/sub/JEv;)V"
                    ),
                    interfaces = listOf("s/lib/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "s/lib/JListener" to classFile(
                    "s/lib/JListener",
                    listOf("on(Lp/ext/Event;Lp/lib/zz/Event;)V", "on(Lp/lib/yy/Other;)V", "je(Lp/lib/zz/Event;)V", "sh(Lp/ext/JEvent;Ls/lib/JEv;)V"),
                    isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // p/lib/Other told relocated alone would let p/lib/, relocated to s/lib/, locate p/lib/Event at s/lib/Event,
        // taking on(p/lib/Event, p/ext/Event) for a shrunk override, so it is not told, as before
        assert(overrides == List(10) { false })
    }

    @Test
    fun `should tell override taking Kotlin class relocated twice which tells the name of neither relocation`() {
        // given
        // like a library bundling o/ext/Event, relocated to p/ext/, which its classes are compiled against,
        // shaded by an app relocating p/ext/ to s/p/ext/: the Kotlin class found by s/p/ext/Event tells o/ext/Event,
        // while the metadata of the class refers to it as p/ext/Event
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JBase").apply {
            functions += functionTaking("pro", "p/ext/Event")
        }
        val resolver = overrideResolver(
            classes = kotlinClasses("s/p/ext/Event" to "o/ext/Event"),
            classFiles = mapOf("p/app/Owner" to classFile("p/app/Owner", listOf("pro(Ls/p/ext/Event;)V"), interfaces = listOf("p/lib/JBase"))),
            unloadableClassFiles = mapOf("p/lib/JBase" to classFile("p/lib/JBase", listOf("pro(Ls/p/ext/Event;)V"), isInterface = true))
        )

        // when
        val isOverride = resolver.isOverride(OverrideResolver.Owner(owner), owner.functions.single())

        // then
        // the name the Kotlin class tells, which no signature of the metadata names, does not tell its JVM method
        // to be the one of no member, so that the member is an override, as before
        assert(isOverride)
    }

    @Test
    fun `should tell relocated Java supertype next to shrunk override paired with JVM method naming Kotlin class which the metadata does not`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, the override on(p/ext/Event, p/lib/Event)
        // shrunk away, next to the JVM-only method of a @JvmStatic function of its companion object, taking p/lib/sub/Event,
        // which no member of the class takes
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/lib/Other")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
        }
        val resolver = overrideResolver(
            classes = kotlinClasses("$shaded/sub/Event" to "p/lib/sub/Event", "p/ext/Event" to "p/ext/Event"),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", listOf("on(L$shaded/Other;)V", "on(Lp/ext/Event;L$shaded/sub/Event;)V"), interfaces = listOf("$shaded/JListener")
                )
            ),
            unloadableClassFiles = mapOf("$shaded/JListener" to classFile("$shaded/JListener", listOf("on(L$shaded/Other;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM-only method names the Kotlin class whose own metadata tells p/lib/sub/Event, so it is not paired
        // with the shrunk member, which would name p/lib/Event so, relocating p/lib/ to two packages, and telling none,
        // nor is it the relocated JVM method of the shrunk member, a shrunk override then, as without relocation
        assert(overrides == listOf(true, true))
    }

    @Test
    fun `should tell override of relocated Java supertype next to shrunk overload paired with JVM method naming class of subpackage`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, the overload on(p/ext/Event, p/lib/Event)
        // shrunk away, next to the JVM-only method of a @JvmOverloads function, the only one of its shape
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/lib/Other")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event", "kotlin/Int")
        }
        val resolver = overrideResolver(
            classes = kotlinClasses("$shaded/sub/Event" to "p/lib/sub/Event", "p/ext/Event" to "p/ext/Event"),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("on(L$shaded/Other;)V", "on(Lp/ext/Event;L$shaded/sub/Event;Lkotlin/Int;)V", "on(Lp/ext/Event;L$shaded/sub/Event;)V"),
                    interfaces = listOf("$shaded/JListener")
                )
            ),
            unloadableClassFiles = mapOf("$shaded/JListener" to classFile("$shaded/JListener", listOf("on(L$shaded/Other;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM-only method names the Kotlin class whose own metadata tells p/lib/sub/Event,
        // so it is not paired with the shrunk overload, which would name p/lib/Event so, relocating p/lib/ to two packages
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should tell relocated Java supertype next to shrunk overload paired with JVM method naming class which tells no name`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, the overload on(p/ext/Event, p/lib/Event)
        // shrunk away, next to the JVM-only method of a @JvmOverloads function, the only one of its shape,
        // taking a class which is not found, or a Java class, so that it does not tell its name, as a Kotlin class would
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/lib/Other")
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event", "kotlin/Int")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("on(L$shaded/Other;)V", "on(Lp/ext/Event;L$shaded/sub/Event;Lkotlin/Int;)V", "on(Lp/ext/Event;L$shaded/sub/Event;)V"),
                    interfaces = listOf("$shaded/JListener")
                )
            ),
            unloadableClassFiles = mapOf("$shaded/JListener" to classFile("$shaded/JListener", listOf("on(L$shaded/Other;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM-only method, paired with the shrunk overload, would tell p/lib/Event relocated to p/app/shaded/p/lib/sub/,
        // against the Java interface, which the class file names p/app/shaded/p/lib/JListener, telling the package
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should tell override of Java supertype taking class relocated apart from its package next to the original ones`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, but p/lib/Other to zz/Other,
        // next to the original Java interface
        val shaded = "p/app/shaded/p/lib"
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/lib/Other")
        }
        val resolver = overrideResolver(
            classes = kotlinClasses("zz/Other" to "p/lib/Other"),
            classFiles = mapOf("p/app/Owner" to classFile("p/app/Owner", listOf("on(Lzz/Other;)V"), interfaces = listOf("$shaded/JListener"))),
            unloadableClassFiles = mapOf(
                "$shaded/JListener" to classFile("$shaded/JListener", listOf("on(Lzz/Other;)V"), isInterface = true),
                "p/lib/JListener" to classFile("p/lib/JListener", listOf("on(Lp/lib/Other;)V"), isInterface = true)
            )
        )

        // when
        val isOverride = resolver.isOverride(OverrideResolver.Owner(owner), owner.functions.single())

        // then
        // the class named zz/Other is not left out for the package the Java interface tells, which would find the relocated interface,
        // taking a class which nothing tells to be p/lib/Other: p/lib/, relocated to two packages, is not told, as before
        assert(isOverride)
    }

    @Test
    fun `should not take member for shrunk override next to JVM methods naming Java class of package relocated to the one of the metadata`() {
        // given
        // like an app shading its dependencies, relocating p/lib/sub/ to p/lib/, and p/lib/ to p/lib/old/,
        // the override sh(p/ext/JEvent, p/lib/JEv) shrunk away, next to the @JvmOverloads function taking p/lib/sub/JEv, a Java class,
        // which the JVM methods name p/lib/JEv, like the class of the shrunk member
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/JEv")
            functions += functionTaking("sh", "p/ext/JEvent", "p/lib/sub/JEv", "kotlin/Int")
        }
        // no supertype is missing, which would call for comparing the JVM methods also without relocation
        val resolver = overrideResolver(
            builtinClasses = mapOf("kotlin/Any" to kmClass("kotlin/Any")),
            loadClass = { name -> Any::class.java.takeIf { name == "java/lang/Object" } },
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("sh(Lp/ext/JEvent;Lp/lib/JEv;Lkotlin/Int;)V", "sh(Lp/ext/JEvent;Lp/lib/JEv;)V"),
                    interfaces = listOf("p/lib/old/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "p/lib/old/JListener" to classFile("p/lib/old/JListener", listOf("sh(Ljava/lang/String;)V"), isInterface = true)
            )
        )

        // when
        val isOverride = resolver.isOverride(OverrideResolver.Owner(owner), owner.functions[1])

        // then
        // nothing tells the JVM method of no member apart from the one of the @JvmOverloads function, which is not shrunk then
        assert(!isOverride)
    }

    @Test
    fun `should tell override of Java supertype taking Kotlin class of package relocated to the one of another class of the metadata`() {
        // given
        // like an app shading its dependencies, relocating p/lib/sub/ to p/lib/, and p/lib/ to p/lib/old/
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("more", "p/lib/sub/Event")
            functions += functionTaking("more", "p/lib/Event")
        }
        val resolver = overrideResolver(
            classes = kotlinClasses("p/lib/Event" to "p/lib/sub/Event", "p/lib/old/Event" to "p/lib/Event"),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner", listOf("more(Lp/lib/Event;)V", "more(Lp/lib/old/Event;)V"), interfaces = listOf("p/lib/old/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "p/lib/old/JListener" to classFile("p/lib/old/JListener", listOf("more(Lp/lib/Event;)V"), isInterface = true)
            )
        )

        // when
        val isOverride = resolver.isOverride(OverrideResolver.Owner(owner), owner.functions.first())

        // then
        // the Kotlin class found by the name p/lib/Event tells that it is p/lib/sub/Event, by its own metadata
        assert(isOverride)
    }

    @Test
    fun `should tell shrunk override next to own JVM method of another member taking the relocated class by its JVM name`() {
        // given
        // a class compiled against a shaded jar, its member sh(p/app/shaded/p/ext/Event) declared as its metadata tells,
        // next to the member sh(p/ext/Event), whose JVM method is removed
        val owner = kmClass("p/app/Owner", supertype = "p/app/JListener").apply {
            functions += functionTaking("sh", "p/ext/Event")
            functions += functionTaking("sh", "p/app/shaded/p/ext/Event")
        }
        val resolver = overrideResolver(
            builtinClasses = mapOf("kotlin/Any" to kmClass("kotlin/Any")),
            classes = kotlinClasses("p/app/shaded/p/ext/Event" to "p/ext/Event"),
            loadClass = { name -> Any::class.java.takeIf { name == "java/lang/Object" } },
            classFiles = mapOf(
                "p/app/Owner" to classFile("p/app/Owner", listOf("sh(Lp/app/shaded/p/ext/Event;)V"), interfaces = listOf("p/app/JListener"))
            ),
            unloadableClassFiles = mapOf(
                "p/app/JListener" to classFile("p/app/JListener", listOf("sh(Ljava/lang/String;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM method is the one of the other member, not the relocated one of the member removed
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not take shrunk overload for override next to JVM method naming class of the metadata as the metadata does`() {
        // given
        // like an app shading only p/ext/, to p/app/shaded/p/ext/, its overload on(p/lib/Event, p/ext/Event) shrunk away,
        // next to a JVM-only method on(p/ext/Event, p/lib/sub/Event), like the one of a @JvmStatic function of its companion object
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/lib/Event", "p/ext/Event")
        }
        val resolver = overrideResolver(
            classes = kotlinClasses("p/app/shaded/p/ext/Event" to "p/ext/Event", "p/lib/Event" to "p/lib/Event"),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("on(Lp/app/shaded/p/ext/Event;Lp/lib/Event;)V", "on(Lp/app/shaded/p/ext/Event;Lp/lib/sub/Event;)V"),
                    interfaces = listOf("p/lib/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "p/lib/JListener" to classFile("p/lib/JListener", listOf("on(Lp/app/shaded/p/ext/Event;Lp/lib/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM method naming p/lib/Event, the Kotlin class whose own metadata tells this name, is the one of the override,
        // telling p/ext/ relocated, and the other one, naming it otherwise, is the one of no member
        assert(overrides == listOf(true, false))
    }

    /**
     * The Kotlin classes found by their JVM names, each declared by the metadata of the name given, which a relocation does not rewrite.
     */
    private fun kotlinClasses(vararg metadataNames: Pair<String, String>): Map<String, KmClass> =
        metadataNames.associate { (jvmName, metadataName) -> jvmName to kmClass(metadataName) }

    @Test
    fun `should not take class relocated to the name of a subpackage of a relocated package for the class of that subpackage`() {
        // given
        // like an app shading its dependencies, relocating p/lib/ to p/app/shaded/p/lib/, but p/lib/sub/ to the root package,
        // and p/ext/ to p/app/shaded/p/lib/sub/, where the classes of p/lib/sub/ would be, when relocated with p/lib/
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event")
            functions += functionTaking("jm", "p/lib/sub/Event")
        }
        val shaded = "p/app/shaded/p/lib"
        val resolver = overrideResolver(
            classes = kotlinClasses("$shaded/sub/Event" to "p/ext/Event", "$shaded/Event" to "p/lib/Event", "Event" to "p/lib/sub/Event"),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("on(L$shaded/sub/Event;L$shaded/Event;)V", "on(L$shaded/sub/Event;LEvent;)V", "jm(LEvent;)V"),
                    interfaces = listOf("$shaded/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "$shaded/JListener" to classFile(
                    "$shaded/JListener", listOf("on(L$shaded/sub/Event;L$shaded/Event;)V", "jm(L$shaded/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the Kotlin class found by the name p/app/shaded/p/lib/sub/Event tells that it is p/ext/Event, by its own metadata
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should not take class relocated to the name of another class of the metadata for that class`() {
        // given
        // like an app shading its dependencies, relocating p/lib/sub/ to p/ext/, and p/ext/ to p/moved/
        val owner = kmClass("p/app/Owner", supertype = "p/lib/JListener").apply {
            functions += functionTaking("on", "p/ext/Event", "p/lib/Event")
            functions += functionTaking("on", "p/ext/Event", "p/lib/sub/Event")
        }
        val resolver = overrideResolver(
            classes = kotlinClasses("p/moved/Event" to "p/ext/Event", "p/ext/Event" to "p/lib/sub/Event", "p/lib/Event" to "p/lib/Event"),
            classFiles = mapOf(
                "p/app/Owner" to classFile(
                    "p/app/Owner",
                    listOf("on(Lp/moved/Event;Lp/lib/Event;)V", "on(Lp/moved/Event;Lp/ext/Event;)V"),
                    interfaces = listOf("p/lib/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "p/lib/JListener" to classFile("p/lib/JListener", listOf("on(Lp/moved/Event;Lp/lib/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the Kotlin class found by the name p/ext/Event tells that it is p/lib/sub/Event, by its own metadata
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell override of relocated owner next to shrunk overload and JVM method of no member of its shape`() {
        // given
        // like an app relocated with its dependencies, from p/ to shaded/p/
        val owner = jvmOverloadsOwner()
        val resolver = overrideResolver(
            classFiles = mapOf(
                "shaded/p/app/Owner" to classFile(
                    "shaded/p/app/Owner",
                    listOf(
                        "on(Lshaded/p/ext/Event;Lshaded/p/lib/Event;)V",
                        "on(Lshaded/p/ext/Event;Lshaded/p/lib/sub/Event;Lkotlin/Int;)V",
                        "on(Lshaded/p/ext/Event;Lshaded/p/lib/sub/Event;)V"
                    ),
                    interfaces = listOf("shaded/p/lib/JListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "shaded/p/lib/JListener" to classFile(
                    "shaded/p/lib/JListener", listOf("on(Lshaded/p/ext/Event;Lshaded/p/lib/Event;)V"), isInterface = true
                )
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/p/app/Owner"), it) }

        // then
        // the JVM method of no member, paired with the shrunk overload, would tell p/lib/ relocated to shaded/p/ext/,
        // against the JVM method of the override, so that the Java interface would not be found by its relocated name
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should find relocated Java supertype of package whose other classes are relocated to the root package`() {
        // given
        // like an app shading its dependencies, relocating lib/ to app/shaded/lib/, except for lib/Event relocated to the root package
        val owner = kmClass("app/Owner", supertype = "lib/Listener").apply {
            functions += functionTaking("emit", "lib/Event")
            functions += functionTaking("on", "lib/Other")
            functions += functionTaking("on", "lib/Third")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("emit(LEvent;)V", "on(Lapp/shaded/lib/Other;)V", "on(Lapp/shaded/lib/Third;)V"),
                    interfaces = listOf("app/shaded/lib/Listener")
                )
            ),
            unloadableClassFiles = mapOf(
                "app/shaded/lib/Listener" to classFile("app/shaded/lib/Listener", listOf("on(Lapp/shaded/lib/Other;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // lib/ is relocated to app/shaded/lib/, its class lib/Event to the root package, one by one
        assert(overrides == listOf(false, true, false))
    }

    @Test
    fun `should find Java supertype of indirect supertype relocated to the root package next to owner relocated by prefix`() {
        // given
        // like relocated by shading from app/ to shaded/app/, the prefix shaded/ not relocating lib/, relocated to the root package
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "lib/Other")
        }
        val resolver = overrideResolver(
            classes = mapOf("shaded/app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf(
                "shaded/app/Owner" to classFile("shaded/app/Owner", listOf("on(LEvent;)V", "on(LOther;)V"), superName = "shaded/app/Mid")
            ),
            unloadableClassFiles = mapOf("Listener" to classFile("Listener", listOf("on(LEvent;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), it) }

        // then
        // the JVM methods of the owner tell the classes of lib/ relocated to the root package, not by the prefix shaded/
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not take overload of the same shape for shrunk override of owner relocated by prefix next to library relocated to the root package`() {
        // given
        // like relocated by shading from app/ to shaded/app/, and lib/ to the root package, lib/sub/ to sub/,
        // the overloads of the owner all of the same shape, its class app/Mid implementing lib/Listener
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event", "ext/Event")
            functions += functionTaking("on", "ext/Event", "lib/Event")
            functions += functionTaking("on", "lib/sub/Event", "ext/Event")
        }
        val resolver = overrideResolver(
            classes = mapOf("shaded/app/Mid" to kmClass("app/Mid", supertype = "lib/Listener")),
            classFiles = mapOf(
                "shaded/app/Owner" to classFile(
                    "shaded/app/Owner",
                    listOf("on(LEvent;Lext/Event;)V", "on(Lext/Event;LEvent;)V", "on(Lsub/Event;Lext/Event;)V"),
                    superName = "shaded/app/Mid"
                ),
                "shaded/app/Mid" to classFile("shaded/app/Mid", listOf(), interfaces = listOf("Listener"))
            ),
            unloadableClassFiles = mapOf("Listener" to classFile("Listener", listOf("on(LEvent;Lext/Event;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), it) }

        // then
        // the prefix shaded/ only guesses where lib/sub/Event is, so the JVM method taking sub/Event might be its relocated one
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should tell relocation of overloads of the same shape by the package prefix relocated for most of them`() {
        // given
        // like relocated by shading from app/ to shaded/app/, and lib/ to the root package, lib/sub/ to sub/,
        // the owner implementing the Java interface app/Listener of the app, taking lib/Event
        val owner = kmClass("app/Owner", supertype = "app/Listener").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "lib/sub/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "shaded/app/Owner" to classFile(
                    "shaded/app/Owner", listOf("on(LEvent;)V", "on(Lsub/Event;)V"), interfaces = listOf("shaded/app/Listener")
                )
            ),
            unloadableClassFiles = mapOf(
                "shaded/app/Listener" to classFile("shaded/app/Listener", listOf("on(LEvent;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), it) }

        // then
        // lib/ relocated to the root package tells both JVM methods, unlike lib/ to sub/, or lib/sub/ to the root package
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not read class files of supertypes when overloads of the same shape are paired by the package prefix`() {
        // given
        // like above, through the class app/Mid of the app
        val owner = kmClass("app/Owner", supertype = "app/Mid").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "lib/sub/Event")
        }
        val classFiles = mapOf(
            "shaded/app/Owner" to classFile("shaded/app/Owner", listOf("on(LEvent;)V", "on(Lsub/Event;)V"), superName = "shaded/app/Mid"),
            "shaded/app/Mid" to classFile("shaded/app/Mid", listOf(), interfaces = listOf("shaded/app/Listener"))
        )
        val reads = mutableListOf<String>()
        val resolver = overrideResolver(
            classes = mapOf("shaded/app/Mid" to kmClass("app/Mid", supertype = "app/Listener")),
            unloadableClassFiles = mapOf(
                "shaded/app/Listener" to classFile("shaded/app/Listener", listOf("on(LEvent;)V"), isInterface = true)
            ),
            readClassFile = { name -> reads += name; classFiles[name] }
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "shaded/app/Owner"), it) }

        // then
        // nothing is left for the class file of app/Mid to tell
        assert(overrides == listOf(true, false))
        assert("shaded/app/Mid" !in reads)
    }

    @Test
    fun `should prefer relocation told by JVM method of its own shape over the package prefix of overloads of the same shape`() {
        // given
        // like an app shading its dependencies, its JVM methods telling lib/Event relocated to shaded/Event,
        // while lib/ relocated to the root package tells the overloads of the same shape best
        val owner = kmClass("app/Owner", supertype = "app/Listener").apply {
            functions += functionTaking("emit", "lib/Event")
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "lib/sub/Event")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("emit(Lshaded/Event;)V", "on(LEvent;)V", "on(Lsub/Event;)V"), interfaces = listOf("app/Listener")
                )
            ),
            unloadableClassFiles = mapOf(
                "app/Listener" to classFile("app/Listener", listOf("emit(Lshaded/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the JVM method of emit, the only one of its shape, tells lib/Event as shaded/Event
        assert(overrides == listOf(true, false, false))
    }

    @Test
    fun `should match relocated parameter types of Java interface of the app implemented by owner which is not relocated`() {
        // given
        // like an app shading its dependencies, its own Java interface app/JavaListener taking the relocated lib/Event
        val owner = kmClass("app/Owner", supertype = "app/JavaListener").apply {
            functions += functionTaking("on", "lib/Event")
            functions += functionTaking("on", "lib/Other")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("on(Lapp/shaded/lib/Event;)V", "on(Lapp/shaded/lib/Other;)V"),
                    interfaces = listOf("app/JavaListener")
                )
            ),
            unloadableClassFiles = mapOf(
                "app/JavaListener" to classFile("app/JavaListener", listOf("on(Lapp/shaded/lib/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not take overload for override of Java supertype of owner relocated to the root package taking types of subpackage`() {
        // given
        // like relocated by shading from test/ to the root package, and test/sub/ to sub/
        val owner = kmClass("test/Owner", supertype = "test/Listener").apply {
            functions += functionTaking("on", "test/sub/Event")
            functions += functionTaking("on", "test/sub/Other")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "Owner" to classFile("Owner", listOf("on(Lsub/Event;)V", "on(Lsub/Other;)V"), interfaces = listOf("Listener"))
            ),
            unloadableClassFiles = mapOf("Listener" to classFile("Listener", listOf("on(Lsub/Event;)V"), isInterface = true))
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "Owner"), it) }

        // then
        // the supertype is relocated with the owner, so only the JVM methods tell test/sub/ relocated to sub/
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should not take overload for override of relocated Java supertype of the root package next to the original one`() {
        // given
        // like an app shading its dependencies, the Java interface Listener of the root package relocated to app/shaded/
        val owner = kmClass("app/Owner", supertype = "Listener").apply {
            functions += functionTaking("on", "Event")
            functions += functionTaking("on", "Other")
        }
        val resolver = overrideResolver(
            classFiles = mapOf(
                "app/Owner" to classFile(
                    "app/Owner", listOf("on(Lapp/shaded/Event;)V", "on(Lapp/shaded/Other;)V"),
                    interfaces = listOf("app/shaded/Listener")
                )
            ),
            unloadableClassFiles = mapOf(
                "Listener" to classFile("Listener", listOf("on(LEvent;)V"), isInterface = true),
                "app/shaded/Listener" to classFile("app/shaded/Listener", listOf("on(Lapp/shaded/Event;)V"), isInterface = true)
            )
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner), it) }

        // then
        // the classes of the root package are relocated one by one, not with every other package
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should match types of Java method of relocated owner by JVM name or by metadata name each`() {
        // given
        // like relocated by shading from test/ to com/test/, the prefix com/ not relocating com/google/,
        // a Java interface taking a type variable bounded by the relocated test/Event, and the com/google/Json
        fun on(bound: String) = function("on").apply {
            typeParameters += KmTypeParameter("E", 0, KmVariance.INVARIANT).apply { upperBounds += type(bound) }
            valueParameters += KmValueParameter("event").apply { type = KmType().apply { classifier = KmClassifier.TypeParameter(0) } }
            valueParameters += KmValueParameter("json").apply { type = type("com/google/Json") }
            signature = JvmMethodSignature("on", "(L$bound;Lcom/google/Json;)V")
        }
        val owner = kmClass("test/Owner", supertype = "test/Listener").apply {
            functions += on("test/Event")
            functions += on("test/Other")
        }
        val listener = ClassWriter(0).apply {
            visit(
                Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT or Opcodes.ACC_INTERFACE,
                "com/test/Listener", null, "java/lang/Object", null
            )
            visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, "on", "(Lcom/test/Event;Lcom/google/Json;)V",
                "<E:Lcom/test/Event;>(TE;Lcom/google/Json;)V", null
            )
            visitEnd()
        }.toByteArray()
        val resolver = overrideResolver(
            classFiles = mapOf(
                "com/test/Owner" to classFile(
                    "com/test/Owner",
                    listOf("on(Lcom/test/Event;Lcom/google/Json;)V", "on(Lcom/test/Other;Lcom/google/Json;)V"),
                    interfaces = listOf("com/test/Listener")
                )
            ),
            unloadableClassFiles = mapOf("com/test/Listener" to listener)
        )

        // when
        val overrides = owner.functions.map { resolver.isOverride(OverrideResolver.Owner(owner, "com/test/Owner"), it) }

        // then
        // the erasure of the type variable is matched by its metadata name, test/Event, and the Json by its JVM name,
        // and so are the JVM methods of the owner, so that the overload is not taken for a shrunk override
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell redundant use-site variance of type parameter of class found by its located name`() {
        // given
        // like relocated by shading from test/ to shaded/test/, with only the shaded jar on the classpath
        fun boxOf(variance: KmVariance) = type("test/Box").apply { arguments += KmTypeProjection(variance, type("test/Item")) }
        val owner = kmClass("test/Owner", supertype = "test/Base").apply {
            functions += function("f").apply { valueParameters += KmValueParameter("box").apply { type = boxOf(KmVariance.INVARIANT) } }
        }
        val base = kmClass("test/Base").apply {
            functions += function("f").apply { valueParameters += KmValueParameter("box").apply { type = boxOf(KmVariance.OUT) } }
        }
        val box = kmClass("test/Box").apply { typeParameters += KmTypeParameter("T", 0, KmVariance.OUT) }
        val resolver = overrideResolver(classes = mapOf("shaded/test/Base" to base, "shaded/test/Box" to box))

        // when
        val isOverride = resolver.isOverride(OverrideResolver.Owner(owner, "shaded/test/Owner"), owner.functions.single())

        // then
        // Box<out Item> is Box<Item>, as Box declares its type parameter covariant
        assert(isOverride)
    }

    @Test
    fun `should not relocate subpackage of package relocated to the root package by relocation of enclosing package`() {
        // given
        val relocation = checkNotNull(Relocation.ofDependencies(mapOf("a" to "shaded/a", "a/b" to ""), emptySet()))

        // when
        val located = listOf(relocation.located("a/X"), relocation.located("a/b/X"), relocation.located("a/b/c/X"))

        // then
        // the subpackages of a/b, relocated to the root package, cannot be told
        assert(located == listOf("shaded/a/X", "X", null))
    }

    @Test
    fun `should not translate back names of root package to which also other packages are relocated`() {
        // given
        // like relocated by shading from app/ to the root package, with the classes of lib/
        val relocation = checkNotNull(Relocation.of("app/Owner", "Owner"))
            .withDependencies(emptyMap(), emptySet(), dependencyClasses = mapOf("lib/Listener" to "Listener"), dependencyRootPackages = setOf("lib"))

        // when
        val unlocated = listOf(relocation.unlocated("Event"), relocation.unlocated("Listener"))

        // then
        // Event might be app/Event or lib/Event, while Listener is told class by class
        assert(unlocated == listOf("Event", "lib/Listener"))
    }

    @Test
    fun `should only guess names of root package and of removed prefix the metadata might refer to`() {
        // given
        // like an app shading its dependencies, relocating the classes of lib/ to the root package
        val rootRelocation = checkNotNull(
            Relocation.ofDependencies(emptyMap(), emptySet(), mapOf("lib/Listener" to "Listener"), setOf("lib"))
        )
        // like relocated by shading from p/app/ to app/
        val removedPrefixRelocation = checkNotNull(Relocation.of("p/app/Owner", "app/Owner"))

        // when
        val unlocated = listOf(rootRelocation.unlocated("Event"), removedPrefixRelocation.unlocated("ext/Event"))
        val guessed = listOf(
            rootRelocation.guessedUnlocated("Event"),
            rootRelocation.guessedUnlocated("Listener"),
            removedPrefixRelocation.guessedUnlocated("ext/Event"),
            removedPrefixRelocation.guessedUnlocated("java/lang/Object")
        )

        // then
        // Event might be a genuine class of the root package, and ext/Event of the package ext/, while a JDK class is never relocated
        assert(unlocated == listOf("Event", "ext/Event"))
        assert(guessed == listOf("lib/Event", null, "p/ext/Event", null))
    }

    @Test
    fun `should tell class which might be relocated to JVM name by its located name, unless relocated elsewhere`() {
        // given
        val rootRelocation = checkNotNull(Relocation.of("app/Owner", "Owner"))
            .withDependencies(emptyMap(), emptySet(), dependencyClasses = mapOf("lib/Listener" to "Listener"), dependencyRootPackages = setOf("lib"))
        val dependencyRelocation = checkNotNull(Relocation.ofDependencies(mapOf("lib" to "shaded/lib"), emptySet()))

        // when
        val mightBeRelocated = listOf(
            rootRelocation.mightBeRelocated("app/Event", "Event"),
            rootRelocation.mightBeRelocated("lib/Event", "Event"),
            dependencyRelocation.mightBeRelocated("lib/Event", "shaded/lib/Event"),
            dependencyRelocation.mightBeRelocated("app/Event", "shaded/lib/Event")
        )

        // then
        // Event, which cannot be translated back, is where app/Event is found, and where lib/Event might be,
        // while shaded/lib/Event is lib/Event, not app/Event
        assert(mightBeRelocated == listOf(true, true, true, false))
    }

    @Test
    fun `should not translate back names of package to which more than one package is relocated`() {
        // given
        val relocation = checkNotNull(Relocation.ofDependencies(mapOf("a" to "shaded", "b" to "shaded", "c" to "other"), emptySet()))

        // when
        val unlocated = listOf(relocation.unlocated("shaded/X"), relocation.unlocated("other/X"))

        // then
        assert(unlocated == listOf("shaded/X", "c/X"))
    }

    @Test
    fun `should find supertype of relocated owner which its class file tells is not relocated by its metadata name`() {
        // given
        // like a class excluded from the relocation, while another jar has a copy relocated with the same prefix
        val owner = kmClass("test/Owner", supertype = "other/Base")
        val resolver = overrideResolver(
            classes = mapOf(
                "other/Base" to kmClass("other/Base", null, "original"),
                "shaded/other/Base" to kmClass("other/Base", null, "relocated")
            ),
            classFiles = mapOf("shaded/test/Owner" to classFile("shaded/test/Owner", "other/Base"))
        )
        val relocated = OverrideResolver.Owner(owner, "shaded/test/Owner")

        // when
        val overrides = listOf(
            resolver.isOverride(relocated, function("original")),
            resolver.isOverride(relocated, function("relocated"))
        )

        // then
        assert(overrides == listOf(true, false))
    }

    @Test
    fun `should tell override of package-private Java method by local class of the same package`() {
        // given
        val javaPackage = "com/xemantic/kotlin/introspection/test/other"
        // the metadata name of a local class starts with '.'
        val owner = kmClass(".$javaPackage/Local", supertype = "$javaPackage/PackagePrivateBase")
        val resolver = overrideResolver(
            loadClass = { name -> if (name == "$javaPackage/PackagePrivateBase") PackagePrivateBase::class.java else null }
        )

        // when
        val isOverride = resolver.isOverride(OverrideResolver.Owner(owner), function("hidden"))

        // then
        assert(isOverride)
    }

    @Test
    fun `should resolve type parameter of outer class of relocated inner class found by its located name`() {
        // given
        // like `class Outer<K> { inner class Inner : Base<String>() { fun accept(value: K) } }`,
        // relocated with the outer class, but not with the base class
        val outer = kmClass("test/Outer").apply { typeParameters += KmTypeParameter("K", 0, KmVariance.INVARIANT) }
        val inner = kmClass("test/Outer.Inner").apply {
            isInner = true
            supertypes += type("test/Base").apply {
                arguments += KmTypeProjection(KmVariance.INVARIANT, type("kotlin/String"))
            }
        }
        val resolver = overrideResolver(classes = mapOf("shaded/test/Outer" to outer, "test/Base" to genericBase("test/Base")))

        // when
        val isOverride = resolver.isOverride(
            OverrideResolver.Owner(inner, "shaded/test/Outer.Inner"), typeParameterFunction("accept", 0)
        )

        // then
        // accept(value: K) overloads accept(value: String), unless K, not found, were taken for an unknown type matching any
        assert(!isOverride)
    }

    @Test
    fun `should cache overridables computed while another thread fails transiently`() {
        // given
        val transientFailures = TransientFailures()
        val base = kmClass("test/Base", null, "foo")
        val owner = kmClass("test/Owner", supertype = "test/Base")
        val lookups = AtomicInteger()
        val lookingUp = CountDownLatch(1)
        val failed = CountDownLatch(1)
        val resolver = overrideResolver(transientFailures = transientFailures) { name ->
            lookups.incrementAndGet()
            if (name == "test/Base" && lookingUp.count > 0) {
                lookingUp.countDown()
                awaitOrFail(failed)
            }
            if (name == "test/Base") base else null
        }
        // a transient failure of a lookup of another computation, on another thread
        val other = testThread {
            awaitOrFail(lookingUp)
            transientFailures.mark()
            failed.countDown()
        }

        // when
        val first = resolver.isOverride(OverrideResolver.Owner(owner), function("foo"))
        joinOrFail(other)
        val lookupsOfFirst = lookups.get()
        val second = resolver.isOverride(OverrideResolver.Owner(owner), function("foo"))

        // then
        assert(first && second)
        assert(lookups.get() == lookupsOfFirst)
    }

    @Test
    fun `should tell DefaultImpls of interface whose class files are not served from its metadata`() {
        // given
        // like an in-memory class loader of a shrunk app, defining the classes without serving their class files,
        // and without the InnerClasses attribute, which R8 removes unless told to keep it
        val fixturesPackage = "com.xemantic.kotlin.introspection.defaultimpls."
        val classLoader = object : ClassLoader(javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(getClassLoadingLock(name)) {
                if (!name.startsWith(fixturesPackage)) return super.loadClass(name, resolve)
                findLoadedClass(name)?.let { return it }
                val bytes = parent.getResourceAsStream(name.replace('.', '/') + ".class")
                    ?.use { it.readBytes() }
                    ?: throw ClassNotFoundException(name)
                withoutInnerClasses(bytes).let { defineClass(name, it, 0, it.size) }
            }
        }
        val failedLoads = mutableListOf<String>()
        fun loadClass(name: String): Class<*>? = try {
            Class.forName(binaryNameOf(name), false, classLoader)
        } catch (_: ClassNotFoundException) {
            failedLoads += name
            null
        }
        fun loadKmClass(name: String): KmClass? = loadClass(name)?.getAnnotation(Metadata::class.java)?.let {
            (KotlinClassMetadata.readStrict(it) as? KotlinClassMetadata.Class)?.kmClass
        }
        val resolver = overrideResolver(classLoader = classLoader, loadClass = ::loadClass, loadKmClass = ::loadKmClass)
        // compiled with -jvm-default=disable, its private overload is only in DefaultImplsGreeter${'$'}DefaultImpls
        val greeter = checkNotNull(loadKmClass("com/xemantic/kotlin/introspection/defaultimpls/DefaultImplsGreeter"))
        val privateOverload = greeter.functions.single { it.name == "greet" && it.visibility == Visibility.PRIVATE }
        // compiled with the default -jvm-default, without any member body, so without DefaultImpls
        val processor = checkNotNull(loadKmClass("com/xemantic/kotlin/introspection/test/OverloadingProcessorInterface"))
        val overload = processor.functions.single { it.name == "process" }

        // when
        val isPrivateOverloadOverride = resolver.isOverride(OverrideResolver.Owner(greeter), privateOverload)
        val isOverloadOverride = resolver.isOverride(OverrideResolver.Owner(processor), overload)

        // then
        // the private overload, absent from the interface itself, is not taken for a shrunk override
        assert(!isPrivateOverloadOverride && !isOverloadOverride)
        // the DefaultImpls class, which an interface without member bodies does not have, is not probed in vain
        assert(failedLoads.none { it.endsWith(".DefaultImpls") })
    }

    @Test
    fun `should not tell property of another JVM type than Java getter of its name as override`() {
        // given
        fun loadClass(name: String): Class<*>? = try {
            Class.forName(binaryNameOf(name), false, javaClass.classLoader)
        } catch (_: ClassNotFoundException) {
            null
        }
        fun loadKmClass(name: String): KmClass? = loadClass(name)?.getAnnotation(Metadata::class.java)?.let {
            (KotlinClassMetadata.readStrict(it) as? KotlinClassMetadata.Class)?.kmClass
        }
        val resolver = overrideResolver(loadClass = ::loadClass, loadKmClass = ::loadKmClass)
        // `val title: Int` next to the `String getTitle()` of the Java superclass, a primitive type never bridged
        val intTitle = checkNotNull(loadKmClass("com/xemantic/kotlin/introspection/test/KotlinIntTitle"))
        // `val subject: String` next to its `Object getSubject()`, which the class does not bridge
        val stringSubject = checkNotNull(loadKmClass("com/xemantic/kotlin/introspection/test/KotlinStringSubject"))

        // when
        val isTitleOverride = resolver.isOverride(OverrideResolver.Owner(intTitle), intTitle.properties.single { it.name == "title" })
        val isSubjectOverride = resolver.isOverride(
            OverrideResolver.Owner(stringSubject), stringSubject.properties.single { it.name == "subject" }
        )

        // then
        assert(!isTitleOverride && !isSubjectOverride)
    }

}

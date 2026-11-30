/*
 * Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package chain

import base.Endianness
import base.getByte
import base.getInt
import base.getLong
import base.getShort
import kdump.ArrayItem
import kdump.ExtraObject
import kdump.GlobalRoot
import kdump.Id
import kdump.IdSize
import kdump.MemoryDump
import kdump.ObjectItem
import kdump.RuntimeType
import kdump.StableRef
import kdump.Thread
import kdump.ThreadRoot
import kdump.Type
import kdump.byteCount
import kdump.buildSyntheticFields
import kdump.id
import kdump.readDump
import java.io.File

/**
 * Kind of the reference edge leading to a chain node.
 * Mirrors the device-side `RetainingEdgeKind` of `src/dfx/debug_agent/cpp/RetainingPath.hpp`.
 */
enum class ChainEdgeKind {
    GC_ROOT,
    INSTANCE_FIELD,
    ARRAY_ELEMENT,
    STABLE_REF,
    EXTRA_OBJECT,
}

/** A node of the host-side reference graph; [className] is a display-only label, never used for matching. */
data class ChainGraphNode(val id: Id, val className: String)

/** A reference edge: the owner node holds [target] through the field / element / handle named [name]. */
data class ChainEdge(val target: Id, val kind: ChainEdgeKind, val name: String)

/**
 * A BFS start of the reference graph.
 *
 * [label] is the edge name of the first chain node:
 * - `GLOBAL` / `STABLE_REF` for the global root set,
 * - `THREAD` for stack, thread-local and thread handle roots,
 * - `STABLE_REF` for the virtual node of a stable reference handle,
 * - `EXTRA_OBJECT` for the runtime's extra object data, which `MemoryDump` writes as a root of its
 *   base object (every allocated extra object is dumped), so the host graph covers extras as well.
 */
data class ChainRoot(val objectId: Id, val label: String)

/** Thrown when the reference graph index of a snapshot would not fit into the configured memory cap. */
class ChainIndexTooLargeException(val estimatedBytes: Long, val maxBytes: Long) :
        Exception("the reference graph index needs about $estimatedBytes bytes, the limit is $maxBytes")

/**
 * Immutable reference graph of one kdump: nodes, their outgoing reference edges and the BFS starts.
 *
 * The K/N heap has no back pointers, so "who holds this object" is answered by a forward walk from
 * the roots and a parent back trace. The index is built once per snapshot and is read-only; it never
 * writes back to the dump file.
 *
 * All `objectOffsets` of a type are treated as `OBJECT` references (they are, by construction of the
 * dump), scalar offsets are not part of the edge set. Offsets are relative to the object data, i.e.
 * to the start of [ObjectItem.byteArray], because `MemoryDump` writes object data without the
 * `TypeInfo*` header and dumps every offset already relative to that data start.
 */
class ChainIndex private constructor(
        private val nodes: Map<Id, ChainGraphNode>,
        private val edges: Map<Id, List<ChainEdge>>,
        val roots: List<ChainRoot>,
) {
    val nodeCount: Int get() = nodes.size

    val edgeCount: Int get() = edges.values.sumOf { it.size }

    /** Rough resident size of the index, used for the memory cap. */
    val estimatedBytes: Long
        get() = nodeCount.toLong() * NODE_ESTIMATED_BYTES + edgeCount.toLong() * EDGE_ESTIMATED_BYTES

    /** True when [id] is an object (or a stable reference handle) of this snapshot. */
    fun contains(id: Id): Boolean = nodes.containsKey(id)

    fun node(id: Id): ChainGraphNode? = nodes[id]

    fun outEdges(id: Id): List<ChainEdge> = edges[id] ?: emptyList()

    companion object {
        /** Default index memory cap (1 GB); `kdumputil chain --max-index-mb` overrides it. */
        const val DEFAULT_MAX_INDEX_BYTES: Long = 1024L * 1024 * 1024

        private const val NODE_ESTIMATED_BYTES = 96L
        private const val EDGE_ESTIMATED_BYTES = 64L
        private const val MAX_TYPE_DEPTH = 64

        /**
         * Builds the graph index of [dump]. Fails fast on [ChainIndexTooLargeException] instead of
         * producing a partial index, so a caller either gets the whole graph or a clear abort reason.
         */
        fun build(dump: MemoryDump, maxBytes: Long = DEFAULT_MAX_INDEX_BYTES): ChainIndex {
            val types = LinkedHashMap<Id, Type>()
            for (item in dump.items) {
                if (item is Type) types[item.id] = item
            }

            // Pass 1: every dumped object, array and extra object is a node, and so is every stable
            // reference handle. Nodes must exist before edges, as edges only keep in-snapshot targets.
            val nodes = LinkedHashMap<Id, ChainGraphNode>()
            for (item in dump.items) {
                when (item) {
                    is ObjectItem -> nodes[item.id] = ChainGraphNode(item.id, className(types[item.typeId]))
                    is ArrayItem -> nodes[item.id] = ChainGraphNode(item.id, className(types[item.typeId]))
                    is ExtraObject -> nodes[item.id] = ChainGraphNode(item.id, "ExtraObject")
                    is StableRef -> nodes[item.id] = ChainGraphNode(item.id, "StableRef")
                    is Type, is Thread, is GlobalRoot, is ThreadRoot -> Unit
                }
                // Check the budget while the node map is still growing: waiting for pass 2 meant a large
                // snapshot could exhaust the heap before the limit was ever evaluated.
                if (nodes.size.toLong() * NODE_ESTIMATED_BYTES > maxBytes) {
                    throw ChainIndexTooLargeException(nodes.size.toLong() * NODE_ESTIMATED_BYTES, maxBytes)
                }
            }

            // Pass 2: outgoing edges of every node.
            val edges = LinkedHashMap<Id, MutableList<ChainEdge>>()
            val fieldNames = HashMap<Id, Map<Int, String>>()
            var edgeCount = 0L

            fun addEdge(owner: Id, target: Id, kind: ChainEdgeKind, name: String) {
                if (target.long == 0L || !nodes.containsKey(target)) return
                edges.getOrPut(owner) { ArrayList() }.add(ChainEdge(target, kind, name))
                edgeCount += 1
            }

            for (item in dump.items) {
                when (item) {
                    is ObjectItem -> {
                        val body = types[item.typeId]?.body as? Type.Body.Object
                        if (body != null) {
                            val names = fieldNames.getOrPut(item.typeId) {
                                fieldNamesOf(item.typeId, types, dump.idSize)
                            }
                            // A stripped object keeps only the pointer values, in object offset order
                            // (see `Converter.reconstructObjectByteArray`), so the read position
                            // differs from the field offset while the name still comes from the offset.
                            val stripped = item.byteArray.size < body.instanceSize
                            for (index in body.objectOffsets.indices) {
                                val offset = body.objectOffsets[index]
                                val readOffset = if (stripped) index * dump.idSize.byteCount else offset
                                val target = readIdAt(item.byteArray, readOffset, dump.endianness, dump.idSize) ?: continue
                                addEdge(item.id, target, ChainEdgeKind.INSTANCE_FIELD, names[offset] ?: "ref#$index")
                            }
                        }
                    }

                    is ArrayItem -> {
                        // Only the object array (`kotlin.Array`) holds references; primitive arrays
                        // store values, not pointers, and must not become edges.
                        val body = types[item.typeId]?.body as? Type.Body.Array
                        if (body != null && body.isObjectArray) {
                            val stride = dump.idSize.byteCount
                            for (index in 0 until item.count) {
                                val target = readIdAt(item.byteArray, index * stride, dump.endianness, dump.idSize) ?: break
                                addEdge(item.id, target, ChainEdgeKind.ARRAY_ELEMENT, "[$index]")
                            }
                        }
                    }

                    is ExtraObject -> {
                        addEdge(item.id, item.baseObjectId, ChainEdgeKind.EXTRA_OBJECT, "baseObject")
                        addEdge(item.id, item.associatedObjectId, ChainEdgeKind.EXTRA_OBJECT, "associatedObject")
                    }

                    // The handle of a stable reference is a virtual node: it is held from outside the
                    // Kotlin heap (ArkTS / native code), and the edge down to the referenced object
                    // makes the cross-language hop explicit in the chain.
                    is StableRef -> addEdge(item.id, item.objectId, ChainEdgeKind.STABLE_REF, "StableRef")

                    else -> Unit
                }

                if (nodes.size.toLong() * NODE_ESTIMATED_BYTES + edgeCount * EDGE_ESTIMATED_BYTES > maxBytes) {
                    throw ChainIndexTooLargeException(
                            nodes.size.toLong() * NODE_ESTIMATED_BYTES + edgeCount * EDGE_ESTIMATED_BYTES,
                            maxBytes,
                    )
                }
            }

            // BFS starts: the global root set, the thread root sets and the stable reference handles.
            // Extra objects are NOT roots: being dumped with extra metadata does not make an object a
            // strong referrer, so seeding them produced EXTRA_OBJECT->target shortcuts that hid - or
            // invented - the real retaining chain.
            val roots = LinkedHashSet<ChainRoot>()
            for (item in dump.items) {
                when (item) {
                    is GlobalRoot -> when (item.source) {
                        GlobalRoot.Source.GLOBAL -> roots += ChainRoot(item.objectId, "GLOBAL")
                        GlobalRoot.Source.STABLE_REF -> roots += ChainRoot(item.objectId, "STABLE_REF")
                    }

                    is ThreadRoot -> roots += ChainRoot(item.objectId, "THREAD")
                    is StableRef -> roots += ChainRoot(item.id, "STABLE_REF")
                    else -> Unit
                }
            }

            return ChainIndex(
                    nodes = nodes,
                    edges = edges,
                    roots = roots.filter { nodes.containsKey(it.objectId) },
            )
        }

        private fun className(type: Type?): String {
            if (type == null) return ""
            return if (type.packageName.isEmpty()) type.relativeName else "${type.packageName}.${type.relativeName}"
        }

        /**
         * Edge name per object offset: the synthetic `object_<n>` names of [buildSyntheticFields] cover
         * every reference offset, and the real field names from the debug information of the type and
         * its supertypes override them. Names are display-only, they never take part in the matching.
         */
        private fun fieldNamesOf(typeId: Id, types: Map<Id, Type>, idSize: IdSize): Map<Int, String> {
            val names = HashMap<Int, String>()
            val type = types[typeId] ?: return names
            val body = type.body as? Type.Body.Object ?: return names

            for (field in body.buildSyntheticFields(idSize)) {
                if (field.type == RuntimeType.OBJECT) names[field.offset] = field.name
            }

            var current: Type? = type
            var depth = 0
            while (current != null && depth < MAX_TYPE_DEPTH) {
                val currentBody = current.body
                if (currentBody is Type.Body.Object) {
                    currentBody.debug?.fields?.forEach { field ->
                        if (field.type == RuntimeType.OBJECT) names[field.offset] = field.name
                    }
                }
                current = types[current.superTypeId]
                depth += 1
            }
            return names
        }

        /** Reads an id of the dump's id size at [offset]; `null` when the field is outside the object data. */
        private fun readIdAt(bytes: ByteArray, offset: Int, endianness: Endianness, idSize: IdSize): Id? {
            if (offset < 0 || offset + idSize.byteCount > bytes.size) return null
            return when (idSize) {
                IdSize.BITS_8 -> id(bytes.getByte(offset))
                IdSize.BITS_16 -> id(bytes.getShort(offset, endianness))
                IdSize.BITS_32 -> id(bytes.getInt(offset, endianness))
                IdSize.BITS_64 -> id(bytes.getLong(offset, endianness))
            }
        }
    }
}

/** Result of loading an index: the index itself plus whether it came from the in-process cache. */
data class ChainIndexLoad(val index: ChainIndex, val cacheHit: Boolean)

/**
 * Process-wide cache of one reference graph index, keyed by the snapshot path, size and modification
 * time. A kdump is parsed once per process: the DevTools panel analyzes several targets of the same
 * Dump and must not re-read a heap of hundreds of megabytes every time. The capacity is one snapshot,
 * so a big heap does not stay resident next to the next one.
 *
 * [ChainIndexCache.load] applies [maxBytes] when it builds an index; a cache hit is returned as is,
 * because the index it holds was already built (and accepted) for the same snapshot.
 */
object ChainIndexCache {
    private data class Key(val path: String, val size: Long, val lastModified: Long)

    private var key: Key? = null
    private var index: ChainIndex? = null

    @Synchronized
    fun load(file: File, maxBytes: Long = ChainIndex.DEFAULT_MAX_INDEX_BYTES): ChainIndexLoad {
        val currentKey = Key(file.absolutePath, file.length(), file.lastModified())
        val cached = index
        if (cached != null && key == currentKey) return ChainIndexLoad(cached, cacheHit = true)

        val loaded = ChainIndex.build(file.readDump(), maxBytes)
        key = currentKey
        index = loaded
        return ChainIndexLoad(loaded, cacheHit = false)
    }

    @Synchronized
    fun clear() {
        key = null
        index = null
    }
}

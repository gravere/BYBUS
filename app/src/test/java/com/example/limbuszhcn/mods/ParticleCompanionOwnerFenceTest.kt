package com.example.limbuszhcn.mods

import org.junit.Assert.*
import org.junit.Test

class ParticleCompanionOwnerFenceTest {
    private fun row(id:Long,parent:Long,name:String,vararg particle:Long)=
        ParticleCompanionOwners.Node(id,id+100,parent,name,particle.toSet())
    private val rule=ParticleCompanionOwners.Rule("fx_example/body/Shield",true,false)

    @Test fun extraUnchangedPeerCannotHideBehindTwoVerifiedCopies() {
        val proof=mapOf(104L to setOf(21L),105L to setOf(22L))
        val declared=listOf(row(1,0,"fx_example"),row(2,1,"body"),
            row(4,2,"Shield",21),row(5,2,"Shield",22))
        ParticleCompanionOwners.Inventory(declared).requireExact(rule,proof)
        val extra=row(6,2,"Shield",23)
        assertThrows(PortableSkin.Incomplete::class.java) {
            ParticleCompanionOwners.Inventory(declared+extra).requireExact(rule,proof)
        }
    }

    @Test fun matchingChecksWrappedCloneSuffixButNotPartialSegment() {
        val known=listOf(row(1,0,"fx_example"),row(2,1,"body"),row(4,2,"Shield",21))
        val nested=listOf(row(10,0,"world"),row(11,10,"fx_example (Clone)"),
            row(12,11,"body(Clone)"),row(13,12,"Shield (Clone)",26))
        val partial=listOf(row(14,0,"other_fx_example"),row(15,14,"body"),row(16,15,"Shield",31))
        val graph=ParticleCompanionOwners.Inventory(known+nested+partial)
        assertEquals(setOf(104L,113L),graph.candidates(rule).map{it.owner}.toSet())
        assertThrows(PortableSkin.Incomplete::class.java){graph.requireExact(rule,mapOf(104L to setOf(21L)))}
        graph.requireExact(rule,mapOf(104L to setOf(21L),113L to setOf(26L)))
    }

    @Test fun localPositionChecksAncestorsEvenWithoutDirectParticles() {
        val graph=ParticleCompanionOwners.Inventory(listOf(
            row(1,0,"fx_example"),row(2,1,"body"),row(4,2,"Shield"),
            row(5,2,"Shield"),row(6,4,"spark",29),row(7,5,"spark",32)
        ))
        val position=ParticleCompanionOwners.Rule(rule.path,false,true)
        assertEquals(listOf(104L,105L),graph.candidates(position).map{it.owner})
        assertThrows(PortableSkin.Incomplete::class.java){graph.requireExact(position,mapOf(104L to setOf(4L)))}
        graph.requireExact(position,mapOf(104L to setOf(4L),105L to setOf(5L)))
    }

    @Test fun multipleParticleComponentsOnCandidateAreNotInterchangeable() {
        val graph=ParticleCompanionOwners.Inventory(listOf(row(1,0,"fx_example"),row(2,1,"body"),
            row(4,2,"Shield",21,22)))
        assertThrows(PortableSkin.Incomplete::class.java) {
            graph.requireExact(rule,mapOf(104L to setOf(21L,22L)))
        }
    }
}

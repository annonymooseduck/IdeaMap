package com.hinz.ideamap.cleanup
import org.junit.Test
import org.junit.Assert.*
class PromptDeliveryDiagnosticTest {
 @Test fun controlsHaveNoSystemAndIdenticalUser(){val p=PromptDeliveryDiagnostic.probes;assertNull(p[0].system);assertNull(p[3].system);assertEquals(1,p.take(4).map{it.user}.distinct().size);assertEquals("4",p[0].expected);assertEquals("4",p[3].expected)}
 @Test fun sentinelsOnlyAppearInSystem(){for(p in PromptDeliveryDiagnostic.probes.slice(1..2)){assertTrue(p.system!!.contains(p.expected));assertFalse(p.user.contains(p.expected));assertTrue(PromptDeliveryDiagnostic.matches(p,p.expected));assertFalse(PromptDeliveryDiagnostic.matches(p,"4"));assertFalse(PromptDeliveryDiagnostic.matches(p,p.expected+" extra"))}}
 @Test fun cleanupProbeKeepsProductionPromptAndValidator(){for(p in PromptDeliveryDiagnostic.probes.drop(4)){assertEquals(CleanupPrompt.system,p.system);assertEquals(CleanupPrompt.user(p.cleanupInput!!),p.user);assertEquals(p.expected,CleanupRules.validate(p.cleanupInput,p.expected));assertTrue(PromptDeliveryDiagnostic.matches(p,p.expected+CleanupRules.END))}}
}

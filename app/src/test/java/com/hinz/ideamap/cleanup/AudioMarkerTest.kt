package com.hinz.ideamap.cleanup
import org.junit.Assert.*
import org.junit.Test
class AudioMarkerTest {
 @Test fun markersCannotBeDeletedOrChangedEvenWithCompletionMarker() {
  for (output in listOf("Words here.","[Music] Words here.","inaudible Words here.")) {
   try { CleanupRules.validate("[inaudible] Words here.",output+CleanupRules.END); fail("Must reject marker change") } catch (_: CleanupRejected) {}
  }
 }
 @Test fun safeRepetitionEditKeepsMarkers() {
  assertEquals("[inaudible] Bring chairs.",CleanupRules.validate("[inaudible] Bring bring chairs.","[inaudible] Bring chairs."+CleanupRules.END))
 }
 @Test fun markerRepetitionIsNotSuggested() { assertTrue(RepetitionSuggestions.find("[noise noise]").isEmpty()) }
 @Test fun comparisonRetainsEntireTexts() { val a="[inaudible] Words";val b="Words";val report=CleanupComparison.report(a,b);assertTrue(report.contains(a));assertTrue(report.endsWith(b));assertFalse(CleanupComparison.preservesMarkers(a,b)) }
}

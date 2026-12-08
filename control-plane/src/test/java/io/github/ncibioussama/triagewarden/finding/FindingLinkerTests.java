package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Roadmap B8c: when a code finding and a DAST alert are the same weakness. */
class FindingLinkerTests {

	@Test
	void aZipMayAddItsTopFolderToThePath() {
		assertThat(FindingLinker.samePath("src/A.java", "shop-main/src/A.java")).isTrue();
		assertThat(FindingLinker.samePath("shop-main\\src\\A.java", "src/A.java")).isTrue();
		assertThat(FindingLinker.samePath("src/A.java", "src/A.java")).isTrue();
		// Not the end of a file name.
		assertThat(FindingLinker.samePath("src/A.java", "src/BA.java")).isFalse();
	}

	@Test
	void theSameWeaknessIsTheSameCweOrAnotherNameForIt() {
		assertThat(FindingLinker.sameWeakness("CWE-89 OWASP-A05:2025", "CWE-89")).isTrue();
		// ZAP and SAST rules name SQL injection and XSS with neighbouring numbers.
		assertThat(FindingLinker.sameWeakness("CWE-943", "CWE-89")).isTrue();
		assertThat(FindingLinker.sameWeakness("CWE-80", "CWE-79")).isTrue();
		// An injection and an XSS in the same method are two weaknesses, even in the same OWASP item.
		assertThat(FindingLinker.sameWeakness("CWE-89 OWASP-A05:2025", "CWE-79 OWASP-A05:2025")).isFalse();
		assertThat(FindingLinker.sameWeakness("", "CWE-89")).isFalse();
		assertThat(FindingLinker.sameWeakness("KIND-dependency", "")).isFalse();
	}
}

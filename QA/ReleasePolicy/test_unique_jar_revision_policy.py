#!/usr/bin/env python3
"""Unit tests for the single-use Metropolis JAR revision policy."""
from __future__ import annotations

import importlib.util
import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path

SCRIPT = Path(__file__).with_name("check_unique_jar_revision.py")
SPEC = importlib.util.spec_from_file_location("jar_revision_policy", SCRIPT)
POLICY = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(POLICY)


class UniqueJarRevisionPolicyTests(unittest.TestCase):
    def test_accepts_integer_and_dotted_revision_formats(self):
        self.assertEqual(POLICY.validate_revision("R129"), "R129")
        self.assertEqual(POLICY.validate_revision("R14.19"), "R14.19")

    def test_rejects_non_release_identifiers(self):
        for value in ("128", "R", "R129-dev", "R1.2.3.4x", ""):
            with self.subTest(value=value), self.assertRaises(POLICY.PolicyError):
                POLICY.validate_revision(value)

    def test_reads_matching_maven_and_plugin_versions(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            pom = root / "pom.xml"
            plugin = root / "plugin.yml"
            pom.write_text(
                '<project xmlns="http://maven.apache.org/POM/4.0.0"><version>R129</version></project>',
                encoding="utf-8",
            )
            plugin.write_text("name: Metropolis\nversion: R129\n", encoding="utf-8")
            self.assertEqual(POLICY.read_build_revision(pom, plugin), "R129")

    def test_rejects_mismatched_maven_and_plugin_versions(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            pom = root / "pom.xml"
            plugin = root / "plugin.yml"
            pom.write_text(
                '<project xmlns="http://maven.apache.org/POM/4.0.0"><version>R129</version></project>',
                encoding="utf-8",
            )
            plugin.write_text("name: Metropolis\nversion: R128\n", encoding="utf-8")
            with self.assertRaisesRegex(POLICY.PolicyError, "Version mismatch"):
                POLICY.read_build_revision(pom, plugin)


    def test_rejects_revision_already_used_by_a_successful_build(self):
        with self.assertRaisesRegex(POLICY.PolicyError, "R128 has already been delivered/recorded"):
            POLICY.check_unique_revision("R128")

    @patch.object(POLICY, "tag_exists", side_effect=lambda tag: tag == POLICY.DELIVERED_TAG_PREFIX + "R132")
    @patch.object(POLICY, "read_registry", return_value=set())
    def test_delivered_marker_permanently_retires_revision(self, _registry, _tag):
        with self.assertRaisesRegex(POLICY.PolicyError, "delivered-JAR tag"):
            POLICY.check_unique_revision("R132")

    @patch.object(POLICY, "published_release_exists", return_value=False)
    @patch.object(POLICY, "tag_is_generated_reservation", return_value=True)
    @patch.object(POLICY, "tag_exists", side_effect=lambda tag: tag == POLICY.TAG_PREFIX + "R132")
    @patch.object(POLICY, "read_registry", return_value=set())
    def test_reclaims_unpublished_generated_reservation(self, _registry, _tag, _generated, _release):
        # An internal validation build did not deliver the JAR; its Actions
        # reservation must not force the user to skip an otherwise unused revision.
        POLICY.check_unique_revision("R132")

    @patch.object(POLICY, "published_release_exists", return_value=True)
    @patch.object(POLICY, "tag_is_generated_reservation", return_value=True)
    @patch.object(POLICY, "tag_exists", side_effect=lambda tag: tag == POLICY.TAG_PREFIX + "R132")
    @patch.object(POLICY, "read_registry", return_value=set())
    def test_published_release_still_retires_revision(self, _registry, _tag, _generated, _release):
        with self.assertRaisesRegex(POLICY.PolicyError, "published GitHub Release"):
            POLICY.check_unique_revision("R132")

    @patch.object(POLICY, "published_release_exists", return_value=False)
    @patch.object(POLICY, "tag_is_generated_reservation", return_value=False)
    @patch.object(POLICY, "tag_exists", side_effect=lambda tag: tag == POLICY.TAG_PREFIX + "R132")
    @patch.object(POLICY, "read_registry", return_value=set())
    def test_unknown_manual_tag_still_blocks_reuse(self, _registry, _tag, _generated, _release):
        with self.assertRaisesRegex(POLICY.PolicyError, "non-workflow tag"):
            POLICY.check_unique_revision("R132")

    def test_registry_contains_prior_successful_revisions_and_rejects_duplicates(self):
        self.assertIn("R128", POLICY.read_registry())
        self.assertIn("R117", POLICY.read_registry())
        self.assertIn("R129", POLICY.read_registry())
        self.assertIn("R130", POLICY.read_registry())
        self.assertIn("R131", POLICY.read_registry())
        self.assertNotIn("R132", POLICY.read_registry())
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "registry.txt"
            path.write_text("R128\nR128\n", encoding="utf-8")
            with self.assertRaisesRegex(POLICY.PolicyError, "duplicate revision"):
                POLICY.read_registry(path)


if __name__ == "__main__":
    unittest.main(verbosity=2)

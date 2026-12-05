import importlib.util
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


class AndroidAutomationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.workspace = Path(self.temp.name)
        self.output = self.workspace / 'output'
        self.environ = patch.dict(os.environ, {'GITHUB_WORKSPACE':str(self.workspace), 'COMPONENT_REPOSITORY':'tader/pocket-office-browser', 'GITHUB_OUTPUT':str(self.output), 'EXPECTED_SHA':''})
        self.environ.start()
        self.addCleanup(self.environ.stop)
        spec = importlib.util.spec_from_file_location('android_ci', Path(__file__).with_name('android-ci.py'))
        self.ci = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.ci)
        self.source = self.ci.SOURCE
        (self.source / 'android').mkdir(parents=True)
        (self.source / '.github').mkdir()
        (self.source / 'android/settings.gradle.kts').write_text('project(":toolkit").projectDir=file("../../pocket-office-toolkit/android/toolkit")')
        (self.source / '.github/components.json').write_text(json.dumps({'pocket-office-toolkit':'b'*40}))
        (self.source / 'VERSION').write_text('0.2.0\n')

    def test_prepare_records_exact_source_and_dependency_revisions(self):
        with patch.object(self.ci, 'run') as command, patch.object(self.ci, 'revision', side_effect=lambda p:'a'*40 if p==self.source else 'b'*40):
            self.ci.prepare()
        self.assertIn('native_required=false', self.output.read_text())
        manifest=json.loads((self.ci.DIST/'build-manifest.json').read_text())
        self.assertEqual({'tader/pocket-office-browser':'a'*40,'tader/pocket-office-toolkit':'b'*40},manifest)
        self.assertTrue(any(c.args[:6]==('git','fetch','--quiet','--depth=1','origin','b'*40) for c in command.call_args_list))

    def test_prepare_rejects_mutable_dependency_refs(self):
        (self.source/'.github/components.json').write_text('{"pocket-office-toolkit":"main"}')
        with patch.object(self.ci,'revision',return_value='a'*40), patch.object(self.ci,'run') as command:
            with self.assertRaises(SystemExit): self.ci.prepare()
            command.assert_not_called()

    def test_prepare_refuses_existing_dependency_directory(self):
        (self.source.parent/'pocket-office-toolkit').mkdir()
        with patch.object(self.ci,'revision',return_value='a'*40), patch.object(self.ci,'run') as command:
            with self.assertRaises(SystemExit): self.ci.prepare()
            command.assert_not_called()

    def test_dispatch_must_match_expected_commit(self):
        with patch.dict(os.environ,{'EXPECTED_SHA':'c'*40}), patch.object(self.ci,'revision',return_value='a'*40), patch.object(self.ci,'run') as command:
            with self.assertRaises(SystemExit): self.ci.prepare()
            command.assert_not_called()

    def test_release_ref_must_match_version_before_building(self):
        with patch.dict(os.environ,{'COMPONENT_MODULE':'browser','PUBLISH':'true','SOURCE_REF':'v99.0.0'}), patch.object(self.ci,'run') as command:
            with self.assertRaises(SystemExit): self.ci.build()
            command.assert_not_called()

    def test_release_collects_aar_from_aar_directory_and_excludes_debug(self):
        self.ci.DIST.mkdir()
        (self.ci.DIST/'build-manifest.json').write_text('{}')
        artifacts=self.source/'android/browser/build/outputs/aar'
        artifacts.mkdir(parents=True)
        (artifacts/'browser-release.aar').write_bytes(b'release')
        (artifacts/'browser-debug.aar').write_bytes(b'debug')
        with patch.dict(os.environ,{'COMPONENT_MODULE':'browser','PUBLISH':'true','SOURCE_REF':'v0.2.0','VERSION_CODE':'2'}), patch.object(self.ci,'run'):
            self.ci.build()
        self.assertTrue((self.ci.DIST/'pocket-office-browser-browser-release.aar').exists())
        self.assertFalse((self.ci.DIST/'pocket-office-browser-browser-debug.aar').exists())
        self.assertIn('browser-release.aar',(self.ci.DIST/'SHA256SUMS').read_text())

    def test_missing_artifact_fails_instead_of_publishing_empty_release(self):
        self.ci.DIST.mkdir()
        (self.ci.DIST/'build-manifest.json').write_text('{}')
        with patch.dict(os.environ,{'COMPONENT_MODULE':'browser','PUBLISH':'true','SOURCE_REF':'v0.2.0','VERSION_CODE':'2'}), patch.object(self.ci,'run'):
            with self.assertRaises(SystemExit): self.ci.build()


if __name__=='__main__': unittest.main()

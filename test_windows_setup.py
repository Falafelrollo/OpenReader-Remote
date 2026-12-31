"""Version source contract (no install or live bridge access)."""
import unittest
from pathlib import Path
from build_windows_setup import bridge_identity, identity_source

class WindowsSetupIdentityTests(unittest.TestCase):
    def test_exact_payload_source(self):
        source=Path(__file__).with_name("bridge.py").read_text(encoding="utf-8")
        version, code=bridge_identity(source)
        generated=identity_source(source)
        self.assertIn(f'BridgeVersion="{version}"',generated)
        self.assertIn(f"BridgeCode={code}",generated)
        self.assertEqual(bridge_identity('BRIDGE_VERSION = "2.72"\nBRIDGE_VERSION_CODE = 76'),("2.72",76))

    def test_invalid_or_drifting_metadata(self):
        for version, code in [('2.72', 'True'), ('2.72', '25'), ('2.72', '999999999999'), ('2.072', '76'), ('2.72\"; \"bad', '76')]:
            with self.subTest(version=version,code=code), self.assertRaises((ValueError,SyntaxError)):
                bridge_identity(f'BRIDGE_VERSION = {version!r}\nBRIDGE_VERSION_CODE = {code}')
        with self.assertRaises(ValueError):
            bridge_identity('BRIDGE_VERSION = "2.72"\nBRIDGE_VERSION = "2.55"\nBRIDGE_VERSION_CODE = 76')
        with self.assertRaises(ValueError):
            bridge_identity('BRIDGE_VERSION = "2.72"')

if __name__=="__main__":unittest.main()

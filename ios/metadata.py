import plistlib
import sys
from pathlib import Path

folder, version, code = sys.argv[1:]
info = dict(
    CFBundleExecutable="SMASH", CFBundleIdentifier="com.bruno.smash",
    CFBundleName="SMASH", CFBundleDisplayName="S.M.A.S.H.",
    CFBundlePackageType="APPL", CFBundleInfoDictionaryVersion="6.0",
    CFBundleShortVersionString=version, CFBundleVersion=code,
    LSRequiresIPhoneOS=True, MinimumOSVersion="16.0", UIDeviceFamily=[1],
    UIRequiredDeviceCapabilities=["arm64"], UILaunchScreen={},
    UIViewControllerBasedStatusBarAppearance=False, UIStatusBarHidden=True,
    UISupportedInterfaceOrientations=["UIInterfaceOrientationLandscapeLeft",
                                      "UIInterfaceOrientationLandscapeRight"],
    NSLocalNetworkUsageDescription="Conectar jogadores e sincronizar a pontuação na rede local.",
)
(Path(folder) / "Info.plist").write_bytes(plistlib.dumps(info))

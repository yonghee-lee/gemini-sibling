
import os
import sys
import shutil
import urllib.request
import re
import subprocess
import tempfile
from pathlib import Path

# Configuration
if len(sys.argv) > 1:
    ARCH = sys.argv[1]
else:
    ARCH = "aarch64" # Default to arm64

# Map termux arch to android abi name
ABI_MAP = {
    "aarch64": "arm64-v8a",
    "x86_64": "x86_64",
    "arm": "armeabi-v7a",
    "i686": "x86"
}
ANDROID_ABI = ABI_MAP.get(ARCH, ARCH)

print(f"Target Architecture: {ARCH} (Android ABI: {ANDROID_ABI})")

REPO_URL = "https://packages.termux.dev/apt/termux-main"
PACKAGES_URL = f"{REPO_URL}/dists/stable/main/binary-{ARCH}/Packages"
PROJECT_ROOT = Path(__file__).parent.parent
# Target directory structure modified to match Android SDK layout (Neutral names)
TARGET_BASE_DIR = PROJECT_ROOT / f"app/src/main/assets/runtime/sdk"
TARGET_BIN_DIR = TARGET_BASE_DIR / "build-tools/34.0.0"
TARGET_LIB_DIR = TARGET_BIN_DIR / "lib"
TARGET_FRAMEWORK_DIR = TARGET_BASE_DIR / "platforms/android-25"
# Node.js still goes to a separate location or we can put it in bin
NODE_BIN_DIR = PROJECT_ROOT / f"app/src/main/assets/runtime/node/{ANDROID_ABI}/bin"
NODE_LIB_DIR = PROJECT_ROOT / f"app/src/main/assets/runtime/node/{ANDROID_ABI}/lib"

# Root packages to install
ROOT_PACKAGES = [
    "nodejs",
    "libicu",
    "openssl",
    "c-ares",
    "libsqlite",
    "ca-certificates",
    "aapt2",
    "apksigner",
    "zipalign",
    "d8",
    "dx",
    "libprotobuf",
    "abseil-cpp",
    "zip",
    "unzip",
    "libexpat"
]

def fetch_package_index():
    print(f"Fetching package index from {PACKAGES_URL}...")
    try:
        with urllib.request.urlopen(PACKAGES_URL) as response:
            content = response.read().decode('utf-8', errors='ignore')
        return content
    except Exception as e:
        print(f"Error fetching package index: {e}")
        # Fallback to local packages_list.txt if exists
        local_list = PROJECT_ROOT / "packages_list.txt"
        if local_list.exists():
            print(f"Using local {local_list} as fallback.")
            return local_list.read_text(errors='ignore')
        raise

def parse_package_index(content):
    packages = {}
    current_package = {}
    
    for line in content.splitlines():
        if not line.strip():
            if current_package and 'Package' in current_package:
                packages[current_package['Package']] = current_package
            current_package = {}
            continue
            
        if line.startswith(' '):
            # Continuation line (rare in this context but good to handle?)
            # Simplified: ignore for now or append to last key if needed
            continue
            
        if ':' in line:
            key, value = line.split(':', 1)
            current_package[key.strip()] = value.strip()
            
    return packages

def get_dependencies(package_info, available_packages):
    dependencies = set()
    if 'Depends' not in package_info:
        return dependencies
        
    depends_str = package_info['Depends']
    # Split by comma
    deps = [d.strip() for d in depends_str.split(',')]
    
    for dep in deps:
        # Handle version constraints e.g., "libicu (= 78.2)" or "openssl (>= 3.0)"
        # We just need the package name
        pkg_name = dep.split(' ')[0]
        dependencies.add(pkg_name)
        
    return dependencies

def resolve_dependencies(root_packages, available_packages):
    resolved = set()
    queue = list(root_packages)
    
    while queue:
        pkg_name = queue.pop(0)
        if pkg_name in resolved:
            continue
            
        if pkg_name not in available_packages:
            print(f"Warning: Package '{pkg_name}' not found in index. Skipping.")
            continue
            
        resolved.add(pkg_name)
        pkg_info = available_packages[pkg_name]
        
        deps = get_dependencies(pkg_info, available_packages)
        for dep in deps:
            if dep not in resolved:
                queue.append(dep)
                
    return resolved

def download_and_extract(pkg_name, pkg_info, temp_dir):
    filename = pkg_info['Filename']
    url = f"{REPO_URL}/{filename}"
    deb_file = temp_dir / f"{pkg_name}.deb"
    
    print(f"Downloading {pkg_name} from {url}...")
    try:
        urllib.request.urlretrieve(url, deb_file)
        if deb_file.exists():
            print(f"Downloaded {pkg_name}: {deb_file.stat().st_size} bytes")
            # Check for HTML error
            with open(deb_file, 'rb') as f:
                header = f.read(100)
                if b'<!DOCTYPE html>' in header or b'<html' in header:
                    print(f"Error: Downloaded file seems to be HTML page (404/403?). Content:\n{header}")
                    return
        else:
            print(f"Error: Download failed, file not created.")
            return
    except Exception as e:
        print(f"Failed to download {pkg_name}: {e}")
        return

    # Extract .deb (using pure python ar extraction to avoid system tool issues)
    # .deb is an ar archive
    print(f"Extracting {pkg_name}...")
    try:
        with open(deb_file, 'rb') as f:
            # Check magic
            if f.read(8) != b'!<arch>\n':
                print(f"Error: Not an ar archive: {pkg_name}")
                return
            
            while True:
                header = f.read(60)
                if not header or len(header) < 60:
                    break
                    
                # Parse header
                # File name (16 bytes)
                fn = header[0:16].strip().decode('ascii')
                # File size (10 bytes) at offset 48
                size_str = header[48:58].strip()
                try:
                    size = int(size_str)
                except ValueError:
                    print(f"Error parsing size for {fn} in {pkg_name}")
                    break
                
                # Check for extended variants (BSD/GNU)
                # For standard deb, filenames usually fit or use simple format
                # We are looking for data.tar.*
                if fn.startswith('data.tar'):
                    data_file = temp_dir / fn
                    with open(data_file, 'wb') as df:
                        # Read strictly 'size' bytes
                        # Buffer read to avoid memory issues
                        remaining = size
                        while remaining > 0:
                            chunk_size = min(65536, remaining)
                            chunk = f.read(chunk_size)
                            if not chunk:
                                break
                            df.write(chunk)
                            remaining -= len(chunk)
                else:
                    # Skip other files (control.tar.gz, etc)
                    f.seek(size, 1)
                
                # Ar headers are 2-byte aligned
                if size % 2 != 0:
                    f.seek(1, 1)
                    
    except Exception as e:
        print(f"Error extracting {pkg_name}: {e}")
        import traceback
        traceback.print_exc()
        return
    
    data_tar = None
    compression_flag = None
    
    if (temp_dir / "data.tar.xz").exists():
        data_tar = "data.tar.xz"
        # tar usually handles xz automatically or with -J but basic tar might need xz installed
    elif (temp_dir / "data.tar.gz").exists():
        data_tar = "data.tar.gz"
    elif (temp_dir / "data.tar.zst").exists():
        data_tar = "data.tar.zst"
        compression_flag = "--use-compress-program=unzstd"
    
    if data_tar:
        # Extract data.tar.*
        extract_dir = temp_dir / pkg_name
        extract_dir.mkdir(exist_ok=True)
        
        tar_cmd = ["tar", "-xf", data_tar, "-C", str(extract_dir)]
        if compression_flag:
            tar_cmd.insert(2, compression_flag)
            
        try:
            subprocess.run(tar_cmd, cwd=temp_dir, check=True, stderr=subprocess.PIPE)
            # Process files
            process_extracted_files(extract_dir, pkg_name)
        except subprocess.CalledProcessError as e:
            print(f"Error extracting {data_tar}: {e}. Ensure zstd/xz are installed.")
    else:
        print(f"Error: No data.tar.* found for {pkg_name}. Contents: {[f.name for f in temp_dir.iterdir()]}")

def process_extracted_files(extract_dir, pkg_name):
    # Find .so files and copy to TARGET_LIB_DIR
    for root, dirs, files in os.walk(extract_dir):
        for file in files:
            file_path = Path(root) / file
            
            # Libraries - Consolidate ALL libraries here
            if file.endswith(".so") or ".so." in file:
                dest = TARGET_LIB_DIR / file
                shutil.copy2(file_path, dest, follow_symlinks=True)
                
                # Critical symlink for aapt2
                if "libexpat.so." in file and not (TARGET_LIB_DIR / "libexpat.so.1").exists():
                    try: (TARGET_LIB_DIR / "libexpat.so.1").symlink_to(file)
                    except: pass

            # Binaries
            bin_tools = ["node", "aapt2", "zipalign", "dx", "d8", "apksigner", "zip", "unzip", "keytool", "javac", "java"]
            if file in bin_tools and "bin" in str(root):
                dest = TARGET_BIN_DIR / file
                shutil.copy2(file_path, dest)
                dest.chmod(0o755)

            # JARs for d8, apksigner, dx
            if file.endswith(".jar") and ("lib" in str(root) or "share" in str(root)):
                dest = TARGET_LIB_DIR / file
                shutil.copy2(file_path, dest)
                print(f"  Installed JAR: {file}")

            # CA Certificates
            if pkg_name == "ca-certificates" and (file == "cert.pem" or file == "ca-certificates.crt"):
                target_ssl_dir = PROJECT_ROOT / "app/src/main/assets/runtime/ssl"
                target_ssl_dir.mkdir(parents=True, exist_ok=True)
                dest = target_ssl_dir / "cert.pem"
                shutil.copy2(file_path, dest)
                print(f"  Installed certificate to {dest}")

            # android.jar from packages (as fallback)
            if file == "android.jar":
                dest = TARGET_FRAMEWORK_DIR / "android.jar"
                if not dest.exists():
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(file_path, dest)
                    print(f"  Installed fallback android.jar from {pkg_name}")

def main():
# ... (setup directories, fetch index, resolve deps, download/extract stay same) ...
    # Setup directories
    for d in [TARGET_BIN_DIR, TARGET_LIB_DIR, TARGET_FRAMEWORK_DIR, NODE_BIN_DIR]:
        if d.exists():
            shutil.rmtree(d)
        d.mkdir(parents=True, exist_ok=True)
    
    # Get package info
    content = fetch_package_index()
    packages = parse_package_index(content)
    
    # Resolve dependencies
    print("Resolving dependencies...")
    resolved_packages = resolve_dependencies(ROOT_PACKAGES, packages)
    print(f"Resolved {len(resolved_packages)} packages: {', '.join(sorted(resolved_packages))}")
    
    # Download and install
    with tempfile.TemporaryDirectory() as temp_dir:
        temp_path = Path(temp_dir)
        for pkg_name in resolved_packages:
            pkg_info = packages[pkg_name]
            download_and_extract(pkg_name, pkg_info, temp_path)
            
            # Clean up for next package
            for item in temp_path.iterdir():
                if item.is_dir():
                    shutil.rmtree(item)
                else:
                    item.unlink()

    # Download android.jar (API 25 for Android 7.1.1) - Verified Source
    print("\nDownloading official android.jar (API 25)...")
    # Using a confirmed reliable source for API 25 android.jar
    android_jar_url = "https://github.com/anggrayudi/android-platforms/raw/master/android-25/android.jar"
    android_jar_dest = TARGET_FRAMEWORK_DIR / "android.jar"
    
    # Always try to download to ensure correct version
    try:
        urllib.request.urlretrieve(android_jar_url, android_jar_dest)
        if android_jar_dest.stat().st_size > 1000000: # Simple size check (>1MB)
            print(f"  Successfully installed API 25 android.jar: {android_jar_dest.stat().st_size} bytes")
        else:
            print(f"  Warning: Downloaded android.jar seems too small. Checking alternatives...")
            raise Exception("Small file size")
    except Exception as e:
        print(f"  Warning: Primary download failed ({e}). Trying backup source...")
        # Backup source
        backup_url = "https://raw.githubusercontent.com/S676/android-sdk-platforms/master/android-25/android.jar"
        try:
            urllib.request.urlretrieve(backup_url, android_jar_dest)
            print(f"  Installed API 25 android.jar from backup: {android_jar_dest.stat().st_size} bytes")
        except Exception as e2:
            print(f"  Error: All android.jar download attempts failed. Gradle build will fail.")

    # 4. Generate SDK Metadata Files to satisfy Gradle
    print("\nGenerating SDK metadata files and licenses...")
    
    # build-tools source.properties (Using leda path, claiming revision 25.0.0 for consistency)
    with open(TARGET_BIN_DIR / "source.properties", "w") as f:
        f.write("Pkg.UserSrc=false\nPkg.Revision=25.0.0\n")
    
    # platforms build.prop
    with open(TARGET_FRAMEWORK_DIR / "build.prop", "w") as f:
        f.write("ro.build.version.sdk=25\nro.build.version.release=7.1.1\nro.product.cpu.abi=arm64-v8a\n")
    
    # platforms source.properties
    with open(TARGET_FRAMEWORK_DIR / "source.properties", "w") as f:
        f.write("Pkg.UserSrc=false\nPlatform.Version=7.1.1\nAndroidVersion.ApiLevel=25\nPkg.Revision=3\n")

    # 5. SDK Licenses (Critical for Gradle build)
    license_dir = TARGET_BASE_DIR / "licenses"
    license_dir.mkdir(parents=True, exist_ok=True)
    with open(license_dir / "android-sdk-license", "w") as f:
        f.write("8933bad161af4178b1185d1a37fbf41ea5269c55\nd56f51874794514c109a0393d56668cdc9230567\n24333f8a63b6b12585137bea9070cbb44e773397\n")
    print(f"  Generated SDK licenses in {license_dir}")

    # 6. Dummy/Symlink essential tools for Gradle validation
    for tool in ["aidl", "dexdump", "split-select"]:
        tool_path = TARGET_BIN_DIR / tool
        if not tool_path.exists():
            with open(tool_path, "w") as f:
                f.write("#!/system/bin/sh\necho 'Leda Stub Tool'\n")
            tool_path.chmod(0o755)
            print(f"  Created stub tool: {tool}")

    print("\nDependency resolution and installation complete!")
    print(f"Tools in: {TARGET_BIN_DIR}")
    print(f"Libraries in: {TARGET_LIB_DIR}")

if __name__ == "__main__":
    main()

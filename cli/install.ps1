# One-line installer for the OpenTunes terminal player (Windows PowerShell).
# Usage: irm https://raw.githubusercontent.com/radiantfalcon/OpenTunes/main/cli/install.ps1 | iex

& {
    $ErrorActionPreference = 'Stop'

    $Repo = 'radiantfalcon/OpenTunes'
    $Tag = if ($env:OPENTUNES_RELEASE_TAG) { $env:OPENTUNES_RELEASE_TAG } else { 'cli-latest' }
    $InstallDir = if ($env:OPENTUNES_HOME) { $env:OPENTUNES_HOME } else { Join-Path $env:LOCALAPPDATA 'OpenTunes' }
    $BinDir = Join-Path $InstallDir 'bin'
    $BaseUrl = "https://github.com/$Repo/releases/download/$Tag"
    $Asset = 'opentunes-windows-x86_64.zip'

    $arch = [System.Runtime.InteropServices.RuntimeInformation]::OSArchitecture
    if ($arch -ne 'X64' -and $arch -ne 'Arm64') {
        throw "Unsupported Windows architecture: $arch"
    }

    $tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("opentunes-" + [System.Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $tmp | Out-Null

    try {
        [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

        $zipPath = Join-Path $tmp $Asset
        $sumsPath = Join-Path $tmp 'SHA256SUMS.txt'
        $installedFromCargo = $false

        Write-Host "Downloading $Asset from $Repo ($Tag)..."
        try {
            Invoke-WebRequest -Uri "$BaseUrl/$Asset" -OutFile $zipPath -UseBasicParsing
        } catch {
            if (Get-Command cargo -ErrorAction SilentlyContinue) {
                Write-Host "Prebuilt archive unavailable; building from source with cargo..."
                New-Item -ItemType Directory -Path $InstallDir -Force | Out-Null
                cargo install --locked --git "https://github.com/$Repo.git" opentunes --root $InstallDir
                $installedFromCargo = $true
            } else {
                throw "Could not download $Asset and cargo is not installed. See https://github.com/$Repo/blob/main/cli/README.md"
            }
        }

        if (-not $installedFromCargo) {
            try {
                Invoke-WebRequest -Uri "$BaseUrl/SHA256SUMS.txt" -OutFile $sumsPath -UseBasicParsing
                $line = Get-Content $sumsPath | Where-Object { $_ -match "\s+\*?$([regex]::Escape($Asset))$" } | Select-Object -First 1
                if ($line) {
                    $expected = ($line -split '\s+')[0].ToLowerInvariant()
                    $actual = (Get-FileHash -Path $zipPath -Algorithm SHA256).Hash.ToLowerInvariant()
                    if ($actual -ne $expected) {
                        throw "Checksum mismatch for $Asset (expected $expected, got $actual)"
                    }
                    Write-Host "Checksum verified for $Asset."
                }
            } catch {
                if ($_.Exception.Message -like 'Checksum mismatch*') { throw }
                Write-Host "Warning: could not fetch SHA256SUMS.txt; skipping checksum verification."
            }

            $extractDir = Join-Path $tmp 'extract'
            Expand-Archive -Path $zipPath -DestinationPath $extractDir -Force
            $source = Join-Path $extractDir 'opentunes'
            if (-not (Test-Path (Join-Path $source 'bin\opentunes.exe'))) {
                throw "Archive did not contain opentunes\bin\opentunes.exe"
            }

            if (Test-Path $InstallDir) {
                Remove-Item -Path $InstallDir -Recurse -Force
            }
            New-Item -ItemType Directory -Path (Split-Path $InstallDir -Parent) -Force | Out-Null
            Move-Item -Path $source -Destination $InstallDir -Force
        }

        # Add bin directory to the user PATH if not already present.
        $userPath = [Environment]::GetEnvironmentVariable('Path', 'User')
        $parts = if ($userPath) { $userPath -split ';' | Where-Object { $_ } } else { @() }
        if (-not ($parts | Where-Object { $_.TrimEnd('\') -ieq $BinDir.TrimEnd('\') })) {
            $newUserPath = (@($parts) + $BinDir) -join ';'
            [Environment]::SetEnvironmentVariable('Path', $newUserPath, 'User')
            Write-Host "Added $BinDir to your user PATH."
        }
        $env:Path = "$BinDir;$env:Path"

        # Install missing external media tools with winget when available.
        $missingPackages = @()
        if (-not (Get-Command ffmpeg -ErrorAction SilentlyContinue)) { $missingPackages += 'Gyan.FFmpeg' }
        if (-not (Get-Command yt-dlp -ErrorAction SilentlyContinue)) { $missingPackages += 'yt-dlp.yt-dlp' }

        if ($missingPackages.Count -gt 0) {
            if (Get-Command winget -ErrorAction SilentlyContinue) {
                foreach ($pkg in $missingPackages) {
                    Write-Host "Installing $pkg with winget..."
                    winget install --id $pkg --exact --silent --accept-package-agreements --accept-source-agreements
                }
                $machinePath = [Environment]::GetEnvironmentVariable('Path', 'Machine')
                $refreshedUserPath = [Environment]::GetEnvironmentVariable('Path', 'User')
                $env:Path = "$BinDir;$refreshedUserPath;$machinePath"
            } else {
                Write-Host "Missing runtime tools. Install them manually (for example: winget install $($missingPackages -join ' ')) and ensure they are on PATH."
            }
        }

        $exe = Join-Path $BinDir 'opentunes.exe'
        Write-Host ""
        Write-Host "Installed OpenTunes CLI to $exe"
        & $exe --check
        if ($LASTEXITCODE -ne 0) {
            Write-Host "Open a new terminal and run 'opentunes --check' after installing any missing tools."
        }
    } finally {
        if (Test-Path $tmp) {
            Remove-Item -Path $tmp -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
}

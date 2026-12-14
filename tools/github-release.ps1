param([switch]$CreateRepository, [switch]$PreviewRelease, [switch]$PublishRelease,
      [switch]$MakePublic, [long]$ResumeReleaseId = 0, [string]$Version = '1.3.3',
      [string]$ReleaseDirectory = '', [switch]$PreviewBuild)
$ErrorActionPreference = 'Stop'
if ($Version -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$') {
    throw 'Version must use major.minor.patch format.'
}
if ($PreviewRelease -and ($PublishRelease -or $CreateRepository)) {
    throw 'PreviewRelease is read-only and cannot be combined with write actions.'
}
if ($MakePublic -and !$PublishRelease) {
    throw 'MakePublic requires PublishRelease.'
}
$projectDirectory = Split-Path -Parent $PSScriptRoot
if ($ReleaseDirectory -eq '') {
    $ReleaseDirectory = Join-Path $projectDirectory 'release'
}
$tag = 'v' + $Version
$androidAsset = 'FreeHDDownload-' + $Version + '-android.apk'
if ($PreviewBuild) {
    $tag += '-preview.1'
    $androidAsset = 'FreeHDDownload-' + $Version + '-android-preview.apk'
}
$downloadAssets = [ordered]@{
    'Android APK' = $androidAsset
    'Windows x64 ZIP' = 'FreeHDDownload-' + $Version + '-windows-x64.zip'
    '源码 ZIP / Source ZIP' = 'FreeHDDownload-' + $Version + '-source.zip'
    'SHA256 校验 / Checksums' = 'SHA256SUMS.txt'
}
$assets = @($downloadAssets.Values)

function Format-ReleaseNotes {
    param([string]$History, [string]$DownloadBase, [System.Collections.IDictionary]$DownloadAssets)

    $currentNotes = ($History -split '(?m)^---[ \t]*\r?$', 2)[0].Trim()
    $downloadLines = @('### 下载 / Downloads', '')
    foreach ($item in $DownloadAssets.GetEnumerator()) {
        $url = $DownloadBase + '/' + [Uri]::EscapeDataString($item.Value)
        $downloadLines += '- [' + $item.Key + '](' + $url + ')'
    }
    return $currentNotes + "`n`n" + ($downloadLines -join "`n")
}

$checksumPath = Join-Path $ReleaseDirectory 'SHA256SUMS.txt'
$repositoryName = 'Free-High-definition-download'
$env:GIT_TERMINAL_PROMPT = '0'
$credentialLines = "protocol=https`nhost=github.com`n`n" | git credential fill 2>$null
$credential = @{}
foreach ($line in $credentialLines) {
    $parts = $line -split '=', 2
    if ($parts.Length -eq 2) {
        $credential[$parts[0]] = $parts[1]
    }
}
if (!$credential.ContainsKey('password')) {
    throw 'Sign into GitHub through Git Credential Manager first.'
}
$headers = @{
    Authorization = 'Bearer ' + $credential['password']
    Accept = 'application/vnd.github+json'
    'X-GitHub-Api-Version' = '2022-11-28'
}
$account = Invoke-RestMethod -Uri 'https://api.github.com/user' -Headers $headers
$repositoryPath = $account.login + '/' + $repositoryName
if ($CreateRepository) {
    $body = @{
        name = $repositoryName
        description = 'Android and Windows app for saving public videos, images and article text from Douyin, Xiaohongshu and Bilibili.'
        private = $false
        auto_init = $false
        has_issues = $true
        has_wiki = $false
    } | ConvertTo-Json
    $created = Invoke-RestMethod -Uri 'https://api.github.com/user/repos' -Headers $headers -Method Post -ContentType 'application/json' -Body $body
    Write-Output ('Created: ' + $created.html_url)
}
if ($PreviewRelease) {
    $checksumLines = Get-Content -LiteralPath $checksumPath
    foreach ($asset in $assets) {
        $file = Join-Path $ReleaseDirectory $asset
        if (!(Test-Path -LiteralPath $file -PathType Leaf)) {
            throw ('Preview asset is missing: ' + $asset)
        }
        if ($asset -ne 'SHA256SUMS.txt') {
            $hash = Get-FileHash -LiteralPath $file -Algorithm SHA256
            if ($checksumLines -notcontains ($hash.Hash.ToLowerInvariant() + '  ' + $asset)) {
                throw ('Preview checksum does not match: ' + $asset)
            }
        }
        Write-Output ($asset + '  ' + (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant())
    }
    $previewCommit = git -c ('safe.directory=' + $projectDirectory.Replace('\', '/')) -C $projectDirectory rev-parse HEAD
    if ($LASTEXITCODE -ne 0) {
        throw 'Cannot identify the preview source commit.'
    }
    Write-Output ('Read-only release preview; commit=' + $previewCommit.Trim() + '; no GitHub changes were made.')
    exit 0
}
if ($PublishRelease) {
    foreach ($asset in $assets) {
        $file = Join-Path $ReleaseDirectory $asset
        if (!(Test-Path -LiteralPath $file -PathType Leaf)) {
            throw ('Release asset is missing: ' + $asset)
        }
    }
    $checksumLines = Get-Content -LiteralPath $checksumPath
    foreach ($asset in $assets) {
        if ($asset -eq 'SHA256SUMS.txt') {
            continue
        }
        $hash = Get-FileHash -LiteralPath (Join-Path $ReleaseDirectory $asset) -Algorithm SHA256
        $expected = $hash.Hash.ToLowerInvariant() + '  ' + $asset
        if ($checksumLines -notcontains $expected) {
            throw ('Release checksum does not match: ' + $asset)
        }
    }
    $commit = git -c ('safe.directory=' + $projectDirectory.Replace('\', '/')) -C $projectDirectory rev-parse HEAD
    if ($LASTEXITCODE -ne 0) {
        throw 'Cannot identify the release source commit.'
    }
    $history = [IO.File]::ReadAllText((Join-Path $projectDirectory 'docs\RELEASE_NOTES.md'))
    $downloadBase = 'https://github.com/' + $repositoryPath + '/releases/download/' + $tag
    $notes = Format-ReleaseNotes -History $history -DownloadBase $downloadBase -DownloadAssets $downloadAssets
    $releaseBody = @{
        tag_name = $tag
        target_commitish = $commit.Trim()
        name = $tag
        body = $notes
        draft = $true
        prerelease = [bool]$PreviewBuild
    } | ConvertTo-Json
    if ($ResumeReleaseId -gt 0) {
        $release = Invoke-RestMethod -Uri ('https://api.github.com/repos/' + $repositoryPath + '/releases/' + $ResumeReleaseId) -Headers $headers
        if (!$release.draft) {
            throw 'Resume is only supported for a draft release.'
        }
        if ($release.tag_name -ne $tag -or $release.target_commitish -ne $commit.Trim()) {
            throw 'Draft release version does not match the requested version.'
        }
    } else {
        try {
            $release = Invoke-RestMethod -Uri ('https://api.github.com/repos/' + $repositoryPath + '/releases/tags/' + $tag) -Headers $headers
            if (!$release.draft) {
                throw ('Version ' + $tag + ' is already published and will not be overwritten.')
            }
            if ($release.target_commitish -ne $commit.Trim()) {
                throw 'Existing draft references a different commit.'
            }
            Write-Output ('Resuming existing draft: ' + $release.html_url)
        } catch {
            $statusCode = 0
            if ($_.Exception.Response -and $_.Exception.Response.StatusCode) {
                $statusCode = [int]$_.Exception.Response.StatusCode
            }
            if ($statusCode -ne 404) {
                throw
            }
            try {
                $reference = Invoke-RestMethod -Uri ('https://api.github.com/repos/' + $repositoryPath + '/git/ref/tags/' + $tag) -Headers $headers
                if ($reference) {
                    throw ('Git tag ' + $tag + ' already exists without a reusable draft release.')
                }
            } catch {
                $referenceStatus = 0
                if ($_.Exception.Response -and $_.Exception.Response.StatusCode) {
                    $referenceStatus = [int]$_.Exception.Response.StatusCode
                }
                if ($referenceStatus -ne 404) {
                    throw
                }
            }
            $release = Invoke-RestMethod -Uri ('https://api.github.com/repos/' + $repositoryPath + '/releases') -Headers $headers -Method Post -ContentType 'application/json; charset=utf-8' -Body $releaseBody
        }
    }
    $uploadBase = $release.upload_url -replace '\{.*$', ''
    foreach ($asset in $assets) {
        $existing = $release.assets | Where-Object { $_.name -eq $asset -and $_.state -eq 'uploaded' }
        if ($existing) {
            $localHash = Get-FileHash -LiteralPath (Join-Path $ReleaseDirectory $asset) -Algorithm SHA256
            $expectedDigest = 'sha256:' + $localHash.Hash.ToLowerInvariant()
            if ($existing.digest -ne $expectedDigest) {
                throw ('Existing draft asset differs from the local file: ' + $asset)
            }
            Write-Output ('Already uploaded: ' + $asset)
            continue
        }
        $file = Join-Path $ReleaseDirectory $asset
        $uri = $uploadBase + '?name=' + [Uri]::EscapeDataString($asset)
        $configuration = 'header = "Authorization: Bearer ' + $credential['password'] + '"'
        $response = $configuration | curl.exe --config - --http1.1 --connect-timeout 15 --max-time 600 --fail-with-body --silent --show-error --request POST --header 'Content-Type: application/octet-stream' --header 'Expect:' --limit-rate 1M --data-binary ('@' + $file) $uri
        if ($LASTEXITCODE -ne 0) {
            throw ('Asset upload failed: ' + $asset)
        }
        $uploaded = $response | ConvertFrom-Json
        $localHash = Get-FileHash -LiteralPath $file -Algorithm SHA256
        if ($uploaded.digest -ne ('sha256:' + $localHash.Hash.ToLowerInvariant())) {
            throw ('Uploaded asset checksum does not match: ' + $asset)
        }
        Write-Output ('Uploaded: ' + $uploaded.name + ' (' + $uploaded.size + ' bytes)')
    }
    if ($MakePublic -or $release.body -cne $notes) {
        $update = @{ body = $notes; draft = !$MakePublic } | ConvertTo-Json
        $release = Invoke-RestMethod -Uri ('https://api.github.com/repos/' + $repositoryPath + '/releases/' + $release.id) -Headers $headers -Method Patch -ContentType 'application/json; charset=utf-8' -Body $update
    }
    if ($MakePublic) {
        Write-Output ('Published release: ' + $release.html_url)
    } else {
        Write-Output ('Draft release assets uploaded and SHA256-verified; it remains private until explicitly confirmed: ' + $release.html_url)
    }
}

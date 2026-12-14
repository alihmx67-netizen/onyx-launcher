# One-time Java 8 compatibility sweep for loader + api sources.
# Mechanical rewrites only: Path.of -> Paths.get, List.of -> Arrays.asList, etc.
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$targets = @(
    "loader\onyx-loader-api\src",
    "loader\onyx-loader-impl\src",
    "api\onyx-api\src"
)

foreach ($dir in $targets) {
    Get-ChildItem -Recurse $dir -Filter *.java | ForEach-Object {
        $path = $_.FullName
        $text = Get-Content $path -Raw -Encoding UTF8
        $orig = $text

        # String.isBlank() (Java 11) -> trim().isEmpty()
        $text = $text -replace '\.isBlank\(\)', '.trim().isEmpty()'

        # String.repeat(n) (Java 11) -> nCopies join
        $text = [regex]::Replace($text, '"([^"]*)"\.repeat\(([^)]+)\)', '(String.join("", java.util.Collections.nCopies(($2), "$1")))')

        # Stream.toList() (Java 16) -> collect(Collectors.toList())
        $text = $text -replace '\.toList\(\)', '.collect(java.util.stream.Collectors.toList())'

        # Path.of (Java 11) -> fully qualified Paths.get
        $text = $text -replace 'Path\.of\(', 'java.nio.file.Paths.get('

        # Set.of() empty -> Collections.emptySet()
        $text = $text -replace 'Set\.of\(\)', 'java.util.Collections.emptySet()'
        $text = $text -replace 'java\.util\.Set\.of\(\)', 'java.util.Collections.emptySet()'

        # Map.of(k1,v1,k2,v2) -> LinkedHashMap literal (2/3-entry forms used in tests)
        $text = [regex]::Replace($text, 'Map\.of\("([^"]+)",\s*([^,()]+?),\s*"([^"]+)",\s*([^()]+?)\)', 'mapOf("$1", $2, "$3", $4)')
        $text = [regex]::Replace($text, 'Map\.of\("([^"]+)",\s*([^()]+?)\)', 'mapOf("$1", $2)')
        $text = [regex]::Replace($text, 'java\.util\.Map\.of\("([^"]+)",\s*([^,()]+?),\s*"([^"]+)",\s*([^()]+?)\)', 'mapOf("$1", $2, "$3", $4)')

        # List.of(...) -> Arrays.asList (after Map/Set handled)
        $text = $text -replace 'List\.of\(\)', 'java.util.Collections.emptyList()'
        $text = [regex]::Replace($text, '(?<![.\w])List\.of\(', 'java.util.Arrays.asList(')
        $text = $text -replace 'java\.util\.List\.of\(', 'java.util.Arrays.asList('

        if ($text -ne $orig) {
            [System.IO.File]::WriteAllText($path, $text, (New-Object System.Text.UTF8Encoding $false))
            Write-Host "rewrote $($_.Name)"
        }
    }
}

# Append mapOf helper into files that use it
foreach ($dir in $targets) {
    Get-ChildItem -Recurse $dir -Filter *.java | ForEach-Object {
        $path = $_.FullName
        $text = Get-Content $path -Raw -Encoding UTF8
        if ($text -match 'mapOf\(') {
            $helper = @'

    // Java 8 compat helper (replaces Map.of).
    private static java.util.Map<String, Object> mapOf(String k1, Object v1) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put(k1, v1);
        return m;
    }

    private static java.util.Map<String, Object> mapOf(String k1, Object v1, String k2, Object v2) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put(k1, v1);
        m.put(k2, v2);
        return m;
    }
'@
            # Insert before the last closing brace
            $idx = $text.LastIndexOf('}')
            $text = $text.Substring(0, $idx) + $helper + "`n}" + $text.Substring($idx + 1)
            [System.IO.File]::WriteAllText($path, $text, (New-Object System.Text.UTF8Encoding $false))
            Write-Host "helper added: $($_.Name)"
        }
    }
}

Write-Host "SWEEP DONE"

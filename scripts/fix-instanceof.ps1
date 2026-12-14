# One-time Java 8 instanceof-pattern sweep for JsonModConfig.java
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$path = Join-Path $root "loader\onyx-loader-impl\src\main\java\net\onyx\loader\config\JsonModConfig.java"
$t = Get-Content $path -Raw -Encoding UTF8

$t = $t.Replace('if (v instanceof Number n) {
            return n.intValue();
        }', 'if (v instanceof Number) {
            return ((Number) v).intValue();
        }')
$t = $t.Replace('if (v instanceof Number n) {
            return n.longValue();
        }', 'if (v instanceof Number) {
            return ((Number) v).longValue();
        }')
$t = $t.Replace('if (v instanceof Number n) {
            return n.doubleValue();
        }', 'if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }')
$t = $t.Replace('if (v instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            }', 'if (v instanceof String) {
            try {
                return Integer.parseInt(((String) v).trim());
            }')
$t = $t.Replace('if (v instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            }', 'if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            }')
$t = $t.Replace('if (v instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            }', 'if (v instanceof String) {
            try {
                return Double.parseDouble(((String) v).trim());
            }')
$t = $t.Replace('if (v instanceof Boolean b) {
            return b;
        }', 'if (v instanceof Boolean) {
            return (Boolean) v;
        }')
$t = $t.Replace('if (v instanceof String s) {
            return s.equalsIgnoreCase("true") || s.equals("1");
        }', 'if (v instanceof String) {
            String s = (String) v;
            return s.equalsIgnoreCase("true") || s.equals("1");
        }')

[System.IO.File]::WriteAllText($path, $t, (New-Object System.Text.UTF8Encoding $false))
$left = (Get-Content $path | Select-String 'instanceof \w+ \w+\)').Count
Write-Host "instanceof patterns left: $left"

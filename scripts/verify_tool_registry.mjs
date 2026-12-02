import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const registryPath = path.join(root, 'contracts', 'tool-registry.json')
const normalExecPath = path.join(root, 'app', 'src', 'main', 'java', 'com', 'kalidroid', 'permission', 'NormalExecutor.kt')
const catalogPath = path.join(root, 'app', 'src', 'main', 'java', 'com', 'kalidroid', 'ui', 'tools', 'ToolCatalog.kt')

const registry = JSON.parse(fs.readFileSync(registryPath, 'utf8'))
if (registry.schema_version !== 1 || !Array.isArray(registry.tools) || registry.tools.length === 0) {
  throw new Error('Invalid contracts/tool-registry.json schema')
}

const normalExecSrc = fs.readFileSync(normalExecPath, 'utf8')
const catalogSrc = fs.readFileSync(catalogPath, 'utf8')

const seen = new Set()
for (const tool of registry.tools) {
  if (!tool.id || !tool.command || !Array.isArray(tool.argv) || tool.argv.length === 0) {
    throw new Error(`Malformed tool entry: ${JSON.stringify(tool)}`)
  }
  if (seen.has(tool.command)) {
    throw new Error(`Duplicate tool command in registry: ${tool.command}`)
  }
  seen.add(tool.command)
  if (!normalExecSrc.includes(`"${tool.command}"`)) {
    throw new Error(`NormalExecutor.kt missing allowlisted command: ${tool.command}`)
  }
  if (!catalogSrc.includes(`"${tool.command}"`)) {
    throw new Error(`ToolCatalog.kt missing tool command: ${tool.command}`)
  }
}

console.log(`OK: Verified ${registry.tools.length} shared host tools across contracts/tool-registry.json, NormalExecutor.kt, and ToolCatalog.kt`)

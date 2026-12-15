param(
    [string]$EnvFile = 'D:/Desenvolvimento/ControleJa-arquivo-local/.local-run/api.env'
)

$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$api = 'controleja-local-api'
$database = 'controleja-local-db'
$databaseVolume = 'controleja-local-pgdata'
$network = 'controleja-local'
$image = 'controleja-local-api:1.0.10'
$healthUrl = 'http://127.0.0.1:8080/actuator/health'

function Invoke-Docker {
    & docker @args
    if ($LASTEXITCODE -ne 0) {
        throw "Docker retornou código $LASTEXITCODE."
    }
}

function Test-Container($Name) {
    $containers = Invoke-Docker ps -a --format '{{.Names}}'
    return $containers -contains $Name
}

if (!(Test-Path -LiteralPath $EnvFile -PathType Leaf)) {
    throw 'Arquivo local de credenciais da API ausente.'
}

# Impede dois Runs simultâneos de disputarem o mesmo contêiner e a mesma porta.
$lock = [Threading.Mutex]::new($false, 'Local\ControleJaDockerDeploy')
if (!$lock.WaitOne(0)) {
    $lock.Dispose()
    throw 'Já existe um deploy local em execução.'
}

try {
    if (!(Test-Container $database)) {
        $volumes = Invoke-Docker volume ls --format '{{.Name}}'
        if ($volumes -notcontains $databaseVolume) {
            throw "Volume $databaseVolume ausente. Restaure o PostgreSQL de teste antes de publicar a API."
        }
        Invoke-Docker create --name $database --restart unless-stopped `
            --publish '127.0.0.1:5433:5432' `
            --mount "type=volume,source=$databaseVolume,target=/var/lib/postgresql/data" `
            postgres:17 | Out-Null
    }
    Invoke-Docker start $database | Out-Null
    $networks = Invoke-Docker network ls --format '{{.Name}}'
    if ($networks -notcontains $network) {
        Invoke-Docker network create $network | Out-Null
    }
    $dbNetworks = Invoke-Docker inspect --format '{{json .NetworkSettings.Networks}}' $database | ConvertFrom-Json
    if ($dbNetworks.PSObject.Properties.Name -notcontains $network) {
        Invoke-Docker network connect $network $database
    }

    Write-Host 'Compilando a API. O servidor anterior continua disponível durante o build.'
    $revision = & git -C $project rev-parse HEAD
    if ($LASTEXITCODE -ne 0) { throw 'Não foi possível identificar o commit local.' }
    Invoke-Docker build --progress=plain --label "org.opencontainers.image.revision=$revision" -t $image $project

    $lanIp = & (Join-Path $PSScriptRoot 'get-local-lan-ipv4.ps1')
    $previous = "$api-previous-$([Guid]::NewGuid().ToString('N'))"
    $renamed = $false
    $wasRunning = $false
    $created = $false
    try {
        if (Test-Container $api) {
            $wasRunning = (Invoke-Docker inspect --format '{{.State.Running}}' $api) -eq 'true'
            Invoke-Docker rename $api $previous
            $renamed = $true
            if ($wasRunning) {
                Invoke-Docker stop $previous | Out-Null
            }
        }
        Invoke-Docker create --name $api --network $network --restart unless-stopped `
            --env-file $EnvFile --publish '127.0.0.1:8080:8080' --publish "${lanIp}:8080:8080" $image | Out-Null
        $created = $true
        Invoke-Docker start $api | Out-Null

        for ($attempt = 0; $attempt -lt 45; $attempt++) {
            $status = $null
            try { $status = (Invoke-RestMethod -Uri $healthUrl -TimeoutSec 2).status }
            catch { Write-Verbose 'Aguardando inicialização da API.' }
            if ($status -eq 'UP') { break }
            if ((Invoke-Docker inspect --format '{{.RestartCount}} {{.State.Status}}' $api) -ne '0 running') {
                break
            }
            Start-Sleep -Seconds 2
        }
        if ($status -ne 'UP') {
            throw 'A nova API não respondeu UP. Consulte o log do Docker.'
        }
    }
    catch {
        if ($created) {
            Write-Warning 'O contêiner novo falhou. Veja o diagnóstico abaixo.'
            try { Invoke-Docker logs --tail 25 $api } catch { Write-Warning 'Log indisponível.' }
            Invoke-Docker rm -f $api | Out-Null
        }
        if ($renamed) {
            Invoke-Docker rename $previous $api
            if ($wasRunning) { Invoke-Docker start $api | Out-Null }
        }
        throw
    }
    if ($renamed) { Invoke-Docker rm $previous | Out-Null }
    Write-Host "API atualizada em $healthUrl (UP)."
}
finally {
    $lock.ReleaseMutex()
    $lock.Dispose()
}

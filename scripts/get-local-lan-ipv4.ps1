$ErrorActionPreference = 'Stop'

$physicalAdapters = @(Get-NetAdapter -Physical | Where-Object Status -eq 'Up')
$routes = Get-NetRoute -AddressFamily IPv4 -DestinationPrefix '0.0.0.0/0' |
    Where-Object { $_.InterfaceIndex -in $physicalAdapters.ifIndex } |
    Sort-Object { $_.RouteMetric + $_.InterfaceMetric }, InterfaceIndex

foreach ($route in $routes) {
    $address = Get-NetIPAddress -AddressFamily IPv4 -InterfaceIndex $route.InterfaceIndex |
        Where-Object { $_.AddressState -eq 'Preferred' -and !$_.SkipAsSource -and $_.IPAddress -notlike '169.254.*' } |
        Select-Object -First 1 -ExpandProperty IPAddress
    if ($address) {
        $address
        return
    }
}

throw 'Nenhum IPv4 de rede local encontrado. Conecte o PC ao Wi-Fi ou Ethernet com gateway e tente novamente.'
